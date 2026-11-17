package com.boatlay.promo.marketing.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.boatlay.promo.api.goods.GoodsStockClient;
import com.boatlay.promo.api.goods.dto.SkuQuantityItem;
import com.boatlay.promo.api.goods.dto.SkuSnapshotVO;
import com.boatlay.promo.api.goods.dto.StockChangeRequest;
import com.boatlay.promo.api.marketing.dto.SeckillActivitySummaryVO;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.marketing.cache.SeckillCacheKeys;
import com.boatlay.promo.marketing.dto.SeckillActivityCreateRequest;
import com.boatlay.promo.marketing.dto.SeckillActivityPageQuery;
import com.boatlay.promo.marketing.dto.SeckillActivityVO;
import com.boatlay.promo.marketing.entity.SeckillActivity;
import com.boatlay.promo.marketing.mapper.SeckillActivityMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 秒杀活动：排期、圈量、预热额度、结束回补。
 *
 * <p>活动期内对外生效的库存是 Redis 里那份额度，DB 的 total_stock 只记录圈走了多少，
 * 用于结束时回补与事后对账；两处不一致时以 Redis 为准，因为抢购只认 Redis。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SeckillActivityService {

    /**
     * 待圈量：活动行已落库、还没圈到库存，对买家不可见（抢购只认进行中）。
     * 这是创建流程的中间态，也是崩溃之后还能找回“这单到底做成没有”的凭据。
     */
    private static final int STATUS_INIT = 0;

    /** 进行中：已圈量并预热 Redis，时间窗口内可抢 */
    private static final int STATUS_RUNNING = 1;

    /** 已结束：额度已释放，抢购入口拿不到键 */
    private static final int STATUS_FINISHED = 2;

    /** 已取消 */
    private static final int STATUS_CANCELLED = 3;

    /** 每人限购件数：防重脚本按一人一名设计，当前不放开 */
    private static final int PER_USER_LIMIT = 1;

    private static final int MAX_PAGE_SIZE = 100;

    /** 可抢活动列表一次最多回多少场：问答场景不需要全量，避免一场大促把内网调用拖成大批量读 */
    private static final int MAX_GRABBABLE = 20;

    /** 买家会场一次最多回多少场：单页展示够用即可，同样是为了把逐条读 Redis 的往返压住 */
    private static final int MAX_ON_SALE = 50;

    /** 活动键在结束时间之后的额外存活时间，给进行中的异步落单与结果查询留缓冲 */
    private static final Duration KEY_GRACE = Duration.ofDays(1);

    /** 待圈量超过这个时长还是待圈量，就认定创建中断了：正常创建只有几次内网调用，毫秒级 */
    private static final Duration CREATE_TIMEOUT = Duration.ofMinutes(2);

    /** 定时任务一轮最多收口多少行：一次扫太多会把内网调用串成一长串 */
    private static final int MAX_BATCH = 200;

    /** 同一 SKU 在同一开抢时间只能有一场：重复提交、两人同时提交都由它拦住 */
    private static final String DUPLICATE_TIP = "该商品在此开抢时间已有秒杀活动，请调整开始时间或先结束原活动";

    private final SeckillActivityMapper activityMapper;

    private final GoodsStockClient goodsStockClient;

    /**
     * 额度计数走 StringRedisTemplate：写入的是原生整数字符串，Lua 的 DECRBY 才能直接做算术。
     * 通用模板的值序列化器是 JSON，写进去会带类型包装，DECRBY 直接报 value is not an integer。
     */
    private final StringRedisTemplate stringRedisTemplate;

    /** 活动快照是对象，用 JSON 模板存，读回来就是原来的类型 */
    private final RedisTemplate<String, Object> redisTemplate;

    /**
     * 创建秒杀活动：落库（待圈量）→ 圈量 → 预热 Redis → 置为进行中。
     *
     * <p>顺序与“先圈量再落库”相反，为的是让每一步失败都留下可回收的痕迹：先有活动行才有 bizId，
     * 圈量与释放都以它为幂等键。圈量成功而进程被杀，清理任务能凭这一行找回那笔额度并还回去；
     * 反过来做只会剩下一个无从追溯的库存差额。状态停在待圈量的活动对买家不可见，中间态再久也抢不到。
     */
    public Long create(String tenantId, SeckillActivityCreateRequest request) {
        LocalDateTime now = LocalDateTime.now();
        if (!request.getEndAt().isAfter(request.getStartAt())) {
            throw new BizException(Code.PARAM_INVALID, "活动结束时间必须晚于开始时间");
        }
        if (request.getEndAt().isBefore(now)) {
            throw new BizException(Code.PARAM_INVALID, "活动结束时间不能早于当前时间");
        }

        SkuSnapshotVO goods = requireSkuSnapshot(tenantId, request.getSkuId());
        if (request.getSeckillPrice().compareTo(goods.getPrice()) >= 0) {
            throw new BizException(Code.PARAM_INVALID,
                    "秒杀价必须低于商品原价 " + goods.getPrice().toPlainString());
        }
        requireNoDuplicate(tenantId, request.getSkuId(), request.getStartAt());

        SeckillActivity activity = buildActivity(tenantId, request, goods);
        try {
            activityMapper.insert(activity);
        } catch (DuplicateKeyException e) {
            // 预查挡不住并发连点：两个请求都查到“没有”再同时插入，只有唯一键能让其中一条退回去
            throw new BizException(Code.PARAM_INVALID, DUPLICATE_TIP);
        }

        lockStock(activity);

        try {
            warmUp(activity);
        } catch (RuntimeException e) {
            // 额度没灌进 Redis 的活动一上线就会显示"已抢完"，宁可当场撤回也不留半个活动。
            // 此处只按 Redis 异常写会漏掉序列化异常——它不属于 DataAccessException，
            // 漏出去就是一圈库存被扣着、行停在待圈量，只能等清理任务两分钟后才收口。
            releaseQuietly(activity, activity.getTotalStock());
            discard(activity);
            log.error("秒杀预热失败已回滚活动: activityId={} skuId={}", activity.getId(), activity.getSkuId(), e);
            throw new BizException(Code.SYSTEM_ERROR, "活动预热失败，请稍后重试");
        }

        markRunning(activity);
        log.info("创建秒杀活动 activityId={} tenantId={} skuId={} totalStock={} endAt={}",
                activity.getId(), tenantId, activity.getSkuId(), activity.getTotalStock(), activity.getEndAt());
        return activity.getId();
    }

    /** 商家侧活动列表：按租户隔离，状态与 SKU 可选过滤，不回填剩余额度 */
    public PageResult<SeckillActivityVO> page(String tenantId, SeckillActivityPageQuery query) {
        int pageNum = Math.max(query.getPageNum(), 1);
        int pageSize = Math.min(Math.max(query.getPageSize(), 1), MAX_PAGE_SIZE);

        IPage<SeckillActivity> page = activityMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<SeckillActivity>()
                        .eq(SeckillActivity::getTenantId, tenantId)
                        .eq(query.getStatus() != null, SeckillActivity::getStatus, query.getStatus())
                        .eq(query.getSkuId() != null, SeckillActivity::getSkuId, query.getSkuId())
                        // startAt 相同的排期靠 id 兜底，分页翻页才不会漏行或重行
                        .orderByDesc(SeckillActivity::getStartAt)
                        .orderByDesc(SeckillActivity::getId));

        List<SeckillActivityVO> records = page.getRecords().stream().map(this::toVO).toList();
        log.info("秒杀活动分页 tenantId={} pageNum={} pageSize={} total={}",
                tenantId, pageNum, pageSize, page.getTotal());
        return new PageResult<>(records, page.getTotal(), pageNum, pageSize);
    }

    /**
     * 买家会场：全平台当前正在开抢的活动，按开抢时间正序，售罄的不进列表。
     *
     * <p>平台商城下买家能逛遍全场，会场自然要跨商家——不再按租户过滤，只认 status 与时间窗口。
     * 与商家列表的差别有三处：不挂权限码（买家要能看）、只保留落在时间窗口内的排期、
     * 逐条回填实时余量——会场卡片要显示"还剩几件"，而这个数只在 Redis 里。
     * 返回项带 tenantId，前端据此显示是哪个商家在办这一场。单次上限 50 场，把逐条读 Redis 的往返压住。
     */
    public List<SeckillActivityVO> listOnSale() {
        LocalDateTime now = LocalDateTime.now();
        List<SeckillActivity> activities = activityMapper.selectList(new LambdaQueryWrapper<SeckillActivity>()
                .eq(SeckillActivity::getStatus, STATUS_RUNNING)
                .le(SeckillActivity::getStartAt, now)
                .ge(SeckillActivity::getEndAt, now)
                .orderByAsc(SeckillActivity::getStartAt)
                .orderByAsc(SeckillActivity::getId)
                .last("limit " + MAX_ON_SALE));

        List<SeckillActivityVO> onSale = new ArrayList<>(activities.size());
        for (SeckillActivity activity : activities) {
            int available = readStock(activity.getId());
            if (available <= 0) {
                continue;
            }
            SeckillActivityVO vo = toVO(activity);
            vo.setAvailableStock(available);
            onSale.add(vo);
        }
        log.info("买家会场活动 候选={} 在售={}", activities.size(), onSale.size());
        return onSale;
    }

    /**
     * 活动详情：商家页与买家页共用，可见范围是本租户。
     * 剩余额度直接读 Redis——DB 记的是圈走多少，不是还剩多少。
     */
    public SeckillActivityVO detail(Long id, String tenantId) {
        SeckillActivityVO vo = toVO(requireTenantActivity(id, tenantId));
        vo.setAvailableStock(readStock(id));
        return vo;
    }

    /**
     * C 端活动详情：跨租户只读，只放行此刻在售的活动。
     *
     * <p>与商家/买家共用的 detail(id, tenantId) 分开：那边按租户圈可见范围，是商家后台的边界，不能为商城放开；
     * 这里对买家敞开，但只认"进行中且落在时间窗口内"。不在售、不存在、别家已收场的活动同一应答
     * "秒杀活动不存在"，免得这个口变成探测别人名下有哪些活动的探针。剩余额度取 Redis，与列表同口径。
     */
    public SeckillActivityVO publicDetail(Long id) {
        SeckillActivity activity = activityMapper.selectById(id);
        LocalDateTime now = LocalDateTime.now();
        boolean onSale = activity != null
                && activity.getStatus() != null && activity.getStatus() == STATUS_RUNNING
                && !now.isBefore(activity.getStartAt()) && !now.isAfter(activity.getEndAt());
        if (!onSale) {
            throw new BizException(Code.PARAM_INVALID, "秒杀活动不存在");
        }
        SeckillActivityVO vo = toVO(activity);
        vo.setAvailableStock(readStock(id));
        return vo;
    }

    /**
     * 活动概况（内部只读，供 AI 服务问答）：按活动 ID 与租户取状态与实时余量，
     * 状态文案与"此刻能否抢"在本服务算好带出——编码含义、时间窗口与售罄判定都归营销侧，
     * 消费方各自复刻一份，规则一改就对不齐。
     *
     * <p>必须按租户过滤：这份概况会被 AI 加工成对外的诊断与问答，内网口不校验租户，
     * 等于让任意登录用户换个活动 ID 就能读到别家的价格与余量。跨租户与不存在同一应答。
     */
    public SeckillActivitySummaryVO summary(Long activityId, String tenantId) {
        SeckillActivity activity = requireTenantActivity(activityId, tenantId);
        return toSummary(activity, readStock(activityId), LocalDateTime.now());
    }

    /**
     * 租户当前可抢的活动：只取进行中且落在时间窗口内的排期，逐条读实时余量后按"此刻真的能抢"过滤。
     * 供 AI 副驾驶回答"现在有哪些能抢"，按开抢时间正序给，先开抢的排前面。
     * 上限 20 场：问答场景不需要全量，防止一场大促把内网调用拖成大批量读。
     */
    public List<SeckillActivitySummaryVO> listGrabbable(String tenantId) {
        LocalDateTime now = LocalDateTime.now();
        List<SeckillActivity> activities = activityMapper.selectList(new LambdaQueryWrapper<SeckillActivity>()
                .eq(SeckillActivity::getTenantId, tenantId)
                .eq(SeckillActivity::getStatus, STATUS_RUNNING)
                .le(SeckillActivity::getStartAt, now)
                .ge(SeckillActivity::getEndAt, now)
                .orderByAsc(SeckillActivity::getStartAt)
                .orderByAsc(SeckillActivity::getId)
                .last("limit " + MAX_GRABBABLE));
        return activities.stream()
                .map(a -> toSummary(a, readStock(a.getId()), now))
                .filter(vo -> Boolean.TRUE.equals(vo.getGrabbable()))
                .toList();
    }

    /** 活动行 + 实时余量组装概况，summary 与 listGrabbable 共用，可抢判定只留这一处 */
    private SeckillActivitySummaryVO toSummary(SeckillActivity activity, int available, LocalDateTime now) {
        SeckillActivitySummaryVO vo = new SeckillActivitySummaryVO();
        vo.setActivityId(activity.getId());
        vo.setActivityName(activity.getActivityName());
        vo.setStatus(activity.getStatus());
        vo.setStatusText(statusText(activity.getStatus()));
        vo.setSkuId(activity.getSkuId());
        vo.setProductTitle(activity.getProductTitle());
        vo.setOriginalPrice(activity.getOriginalPrice());
        vo.setSeckillPrice(activity.getSeckillPrice());
        vo.setTotalStock(activity.getTotalStock());
        vo.setAvailableStock(available);
        vo.setPerUserLimit(activity.getPerUserLimit());
        vo.setStartAt(activity.getStartAt());
        vo.setEndAt(activity.getEndAt());

        boolean grabbable = activity.getStatus() == STATUS_RUNNING
                && !now.isBefore(activity.getStartAt())
                && !now.isAfter(activity.getEndAt())
                && available > 0;
        vo.setGrabbable(grabbable);
        vo.setGrabTip(grabbable
                ? "可抢购，当前剩余 " + available + " 件"
                : notGrabbableReason(activity, now, available));
        return vo;
    }

    /** 不能抢时给一句人话缘由，按状态→未开始→已结束→售罄的优先级判定 */
    private String notGrabbableReason(SeckillActivity activity, LocalDateTime now, int available) {
        if (activity.getStatus() != STATUS_RUNNING) {
            return statusText(activity.getStatus()) + "，已不可抢购";
        }
        if (now.isBefore(activity.getStartAt())) {
            return "活动尚未开始，" + activity.getStartAt() + " 开抢";
        }
        if (now.isAfter(activity.getEndAt())) {
            return "活动已过结束时间";
        }
        if (available <= 0) {
            return "手慢了，额度已抢完";
        }
        return "当前不可抢购";
    }

    /** 状态编码到可读文案的映射只留这一处 */
    private String statusText(Integer status) {
        if (status == null) {
            return "未知";
        }
        return switch (status) {
            case STATUS_INIT -> "创建中";
            case STATUS_RUNNING -> "进行中";
            case STATUS_FINISHED -> "已结束";
            case STATUS_CANCELLED -> "已取消";
            default -> "未知";
        };
    }

    /**
     * 结束活动：状态先落定，再摘额度键，最后把没卖完的量还给商品。
     *
     * <p>商家手动结束与到期自动结束走同一条 close，两边各写一遍迟早只改一处。
     * 抢不到状态 CAS 说明别的执行者已经收过口，直接报错让商家刷新。
     */
    public void finish(Long id, String tenantId) {
        SeckillActivity activity = requireTenantActivity(id, tenantId);
        if (activity.getStatus() != STATUS_RUNNING) {
            throw new BizException(Code.PARAM_INVALID, "仅进行中的活动可以结束");
        }
        if (!close(activity)) {
            throw new BizException(Code.PARAM_INVALID, "活动状态已变更，请刷新后重试");
        }
    }

    /**
     * 到期收口：把过了结束时间却仍在进行中的活动结束掉，没卖完的额度还给商品。
     *
     * <p>抢购接口靠时间窗口自会拒绝，但活动状态与圈走的库存不会自己变——没人手动结束，
     * 那份额度就一直挂在活动外面，商家看着库存少了、账上又没有成交。
     * 每轮只扫一批（MAX_BATCH），单场失败不拖累整批，下一轮还会扫到它。
     *
     * @return 本轮真正收口的场数
     */
    public int closeExpired() {
        List<SeckillActivity> expired = activityMapper.selectList(new LambdaQueryWrapper<SeckillActivity>()
                .eq(SeckillActivity::getStatus, STATUS_RUNNING)
                .le(SeckillActivity::getEndAt, LocalDateTime.now())
                .orderByAsc(SeckillActivity::getEndAt)
                .orderByAsc(SeckillActivity::getId)
                .last("limit " + MAX_BATCH));
        int closed = 0;
        for (SeckillActivity activity : expired) {
            try {
                if (close(activity)) {
                    closed++;
                }
            } catch (RuntimeException e) {
                log.error("到期收口失败，下一轮重试: activityId={}", activity.getId(), e);
            }
        }
        return closed;
    }

    /**
     * 清理中断的创建：状态停在待圈量的行说明创建流程没走到最后（进程被杀、内网调用超时）。
     * 这行对买家不可见，但库存可能已经被圈走——直接删行就等于把那部分额度永久扣在商品外面。
     *
     * <p>判定办法是重放一次幂等圈量。商品侧按 (bizId, skuId) 认账：
     * 回成功说明当初确实扣了（或这一下刚补扣上），接着释放再删行；
     * 回 400 说明从来没扣进去（库存不足、商品已下架），删行即可；
     * 其余异常一律说不清，留到下一轮——宁可多跑几轮，也不能凭猜把库存加回去。
     *
     * <p>只碰超过 CREATE_TIMEOUT 的行：正常创建是毫秒级的几次内网调用，
     * 这段缓冲是为了不跟正在跑的创建抢同一条记录。
     *
     * @return 本轮清理掉的行数
     */
    public int cleanupAbandoned() {
        List<SeckillActivity> abandoned = activityMapper.selectList(new LambdaQueryWrapper<SeckillActivity>()
                .in(SeckillActivity::getStatus, STATUS_INIT, STATUS_CANCELLED)
                .le(SeckillActivity::getCreatedAt, LocalDateTime.now().minus(CREATE_TIMEOUT))
                .orderByAsc(SeckillActivity::getId)
                .last("limit " + MAX_BATCH));
        int cleaned = 0;
        for (SeckillActivity activity : abandoned) {
            try {
                // 先把自己作废再动库存：状态 0→3 是独占的，抢不到说明创建流程刚跑完或别的实例已接手
                if (activity.getStatus() == STATUS_INIT && !abandon(activity)) {
                    continue;
                }
                if (lockWasApplied(activity)) {
                    releaseQuietly(activity, activity.getTotalStock());
                }
                activityMapper.deleteById(activity.getId());
                evictCache(activity.getId());
                cleaned++;
                log.warn("清理中断的秒杀创建 activityId={} skuId={} totalStock={}",
                        activity.getId(), activity.getSkuId(), activity.getTotalStock());
            } catch (RuntimeException e) {
                log.error("清理中断的秒杀创建失败，下一轮重试: activityId={}", activity.getId(), e);
            }
        }
        return cleaned;
    }

    /**
     * 收口一场活动：状态 1→2，摘额度键，把没卖完的量还给商品。
     *
     * <p>顺序与订单取消同一套取舍：DB 状态是事实源，Redis 额度与商品库存都是衍生数据，
     * 反过来先摘额度会出现"额度已删但活动仍在进行中"的窗口，用户照样能抢、抢完落不了单。
     * 摘键用 getAndDelete 一次原子取删：先 GET 再 DEL 之间被人抢走的量会让回补数偏大。
     * 回补按活动 ID 幂等，多实例定时任务与人工结束撞在一起也不会把库存加两次。
     * 快照与已抢名单不删，进行中的异步落单还要读快照，它们随 TTL 自然过期。
     *
     * @return true 本方法真正完成了收口；false 状态已被别人改过
     */
    private boolean close(SeckillActivity activity) {
        int rows = activityMapper.update(null, new LambdaUpdateWrapper<SeckillActivity>()
                .eq(SeckillActivity::getId, activity.getId())
                .eq(SeckillActivity::getStatus, STATUS_RUNNING)
                .set(SeckillActivity::getStatus, STATUS_FINISHED));
        if (rows == 0) {
            return false;
        }

        int available = parseStock(stringRedisTemplate.opsForValue()
                .getAndDelete(SeckillCacheKeys.stockKey(activity.getId())));
        // 卖光了的活动没有可还的量，台账就停在已圈量——那批量是真成交，不是滞留
        if (available > 0) {
            releaseQuietly(activity, available);
        }
        log.info("结束秒杀活动 activityId={} skuId={} 释放额度={}",
                activity.getId(), activity.getSkuId(), available);
        return true;
    }

    /**
     * 待圈量 → 进行中：带旧状态的 CAS。被清理任务判过中断的活动抢不到这一步，不会重新点亮。
     * 抢不到说明清理任务已经收过口、额度也还回去了，这里只能收尾并报错。
     */
    private void markRunning(SeckillActivity activity) {
        int rows = activityMapper.update(null, new LambdaUpdateWrapper<SeckillActivity>()
                .eq(SeckillActivity::getId, activity.getId())
                .eq(SeckillActivity::getStatus, STATUS_INIT)
                .set(SeckillActivity::getStatus, STATUS_RUNNING));
        if (rows > 0) {
            activity.setStatus(STATUS_RUNNING);
            // 预热发生在置进行中之前，快照里存的还是待圈量；抢购只判快照里的状态，
            // 不在这里覆盖，活动建成了也会一直被当成不可抢
            refreshSnapshot(activity);
            return;
        }
        // 释放与清理任务重复也无妨：商品侧按活动 ID 认账，第二次是空操作
        releaseQuietly(activity, activity.getTotalStock());
        evictCache(activity.getId());
        log.error("活动创建超时，已被清理任务收回: activityId={}", activity.getId());
        throw new BizException(Code.SYSTEM_ERROR, "活动创建未完成，请稍后刷新列表确认");
    }

    /**
     * 状态落定后重写快照：额度键的值不变，只把带新状态的快照覆盖上去。
     * 重写失败就摘掉旧快照——留着它等于让过期状态一直生效，下次抢购回库重建能拿到最新状态。
     */
    private void refreshSnapshot(SeckillActivity activity) {
        try {
            warmUp(activity);
        } catch (RuntimeException e) {
            log.warn("活动快照刷新失败，摘掉旧快照改由抢购回库重建: activityId={}", activity.getId(), e);
            try {
                redisTemplate.delete(SeckillCacheKeys.snapshotKey(activity.getId()));
            } catch (RuntimeException deleteFailure) {
                log.warn("旧快照摘除失败，将随 TTL 自然过期: activityId={}", activity.getId(), deleteFailure);
            }
        }
    }

    /** 撤掉一张没建成的活动：带状态条件删，晚到的定时任务不会跟它抢同一条 */
    private void discard(SeckillActivity activity) {
        activityMapper.delete(new LambdaQueryWrapper<SeckillActivity>()
                .eq(SeckillActivity::getId, activity.getId())
                .eq(SeckillActivity::getStatus, STATUS_INIT));
        evictCache(activity.getId());
    }

    /** 把中断的创建就地作废：状态 0→3 是独占的，抢不到说明创建流程或别的实例已经接手 */
    private boolean abandon(SeckillActivity activity) {
        int rows = activityMapper.update(null, new LambdaUpdateWrapper<SeckillActivity>()
                .eq(SeckillActivity::getId, activity.getId())
                .eq(SeckillActivity::getStatus, STATUS_INIT)
                .set(SeckillActivity::getStatus, STATUS_CANCELLED));
        return rows > 0;
    }

    /**
     * 重放圈量，回答"当初到底扣没扣"。回 400 是商品侧明确说没扣；其余异常都当作还说不清，
     * 抛出去让调用方留到下一轮，不能拿猜测去改库存。
     */
    private boolean lockWasApplied(SeckillActivity activity) {
        Result<Void> result = goodsStockClient.lock(buildStockRequest(activity, activity.getTotalStock()));
        if (result == null) {
            throw new IllegalStateException("圈量重放无应答: activityId=" + activity.getId());
        }
        if (result.getCode() == Code.SUCCESS.getCode()) {
            return true;
        }
        if (result.getCode() == Code.PARAM_INVALID.getCode()) {
            return false;
        }
        throw new IllegalStateException("圈量重放应答无法判定: activityId=" + activity.getId()
                + " code=" + result.getCode() + " message=" + result.getMessage());
    }

    /** 同一 SKU 在同一开抢时间只能有一场：先查一遍给人话提示，并发透过去的那部分由唯一键兜底 */
    private void requireNoDuplicate(String tenantId, Long skuId, LocalDateTime startAt) {
        Long exists = activityMapper.selectCount(new LambdaQueryWrapper<SeckillActivity>()
                .eq(SeckillActivity::getTenantId, tenantId)
                .eq(SeckillActivity::getSkuId, skuId)
                .eq(SeckillActivity::getStartAt, startAt));
        if (exists != null && exists > 0) {
            throw new BizException(Code.PARAM_INVALID, DUPLICATE_TIP);
        }
    }

    /**
     * 预热：额度与快照两个键，TTL 覆盖整个活动窗口再留一天缓冲。
     * 键不设置过期时间会永久占着内存，活动多了就是隐形泄漏。
     *
     * <p>公开并返回 VO：抢购时发现快照丢了（Redis 重启、误清）要能在读库后重建同一份缓存，
     * 两处各自写法就会给出不一致的 TTL，活动结束时间过了键还活着是最难查的一种。
     */
    public SeckillActivityVO warmUp(SeckillActivity activity) {
        Duration ttl = cacheTtl(activity.getEndAt());
        stringRedisTemplate.opsForValue().set(SeckillCacheKeys.stockKey(activity.getId()),
                String.valueOf(activity.getTotalStock()), ttl);
        redisTemplate.opsForValue().set(SeckillCacheKeys.snapshotKey(activity.getId()), toVO(activity), ttl);
        return toVO(activity);
    }

    /**
     * 活动缓存的存活时长：算到结束时间之后再多留一天。
     * 已抢名单也用这个值——名单比活动先过期，同一个人就能在过期后再抢一份，限购形同虚设。
     */
    public Duration cacheTtl(LocalDateTime endAt) {
        return Duration.between(LocalDateTime.now(), endAt).plus(KEY_GRACE);
    }

    /**
     * 读活动快照：抢前第一站，只读 Redis。
     * 未命中就查库并重建——缓存丢了不能把抢购接口打死，宁可多打一次库。
     * 重建时额度一并写回：只剩快照没有额度，抢购会全部判定成"不可抢"。
     */
    public SeckillActivityVO cachedSnapshot(Long activityId) {
        Object cached = redisTemplate.opsForValue().get(SeckillCacheKeys.snapshotKey(activityId));
        if (cached instanceof SeckillActivityVO snapshot) {
            return snapshot;
        }
        SeckillActivity activity = activityMapper.selectById(activityId);
        if (activity == null) {
            throw new BizException(Code.PARAM_INVALID, "秒杀活动不存在");
        }
        log.warn("秒杀快照缓存未命中，已按库内数据重建: activityId={}", activityId);
        return warmUp(activity);
    }

    /** 商品快照：建活动前校验归属与在售，顺带取 spuId 与原价，秒杀页的价格口径由它锚定 */
    private SkuSnapshotVO requireSkuSnapshot(String tenantId, Long skuId) {
        Result<SkuSnapshotVO> result = goodsStockClient.snapshot(skuId, tenantId);
        if (result == null || result.getCode() != Code.SUCCESS.getCode() || result.getData() == null) {
            throw new BizException(Code.PARAM_INVALID,
                    result == null ? "商品信息获取失败" : result.getMessage());
        }
        return result.getData();
    }

    /**
     * 圈量：失败分两类处理，因为"扣没扣"的确定性不一样。
     *
     * <p>商品侧明确回 400（库存不足、商品下架）就是没扣，活动行直接撤掉，让商家改完重提；
     * 超时、5xx、无应答则说不清，行必须留着——清理任务会重放一次幂等圈量把结果问清楚，
     * 然后再还量、删行。凭猜把行删了，那笔已扣的库存就再也找不回来了。
     */
    private void lockStock(SeckillActivity activity) {
        Result<Void> result;
        try {
            result = goodsStockClient.lock(buildStockRequest(activity, activity.getTotalStock()));
        } catch (RuntimeException e) {
            log.error("圈量调用失败，结果未知，留待清理任务判定: activityId={}", activity.getId(), e);
            throw new BizException(Code.SYSTEM_ERROR, "活动创建未完成，请稍后刷新列表确认");
        }
        if (result != null && result.getCode() == Code.PARAM_INVALID.getCode()) {
            discard(activity);
            throw new BizException(Code.PARAM_INVALID, result.getMessage());
        }
        if (result == null || result.getCode() != Code.SUCCESS.getCode()) {
            log.error("圈量应答异常，结果未知，留待清理任务判定: activityId={} result={}",
                    activity.getId(), result == null ? "null" : result.getCode());
            throw new BizException(Code.SYSTEM_ERROR, "活动创建未完成，请稍后刷新列表确认");
        }
    }

    /**
     * 按活动 ID 释放圈量：失败只告警不抛错。
     * 这是收口路径，再抛会把主流程的真实结果盖掉；库存差额留给台账与日志对账。
     *
     * <p>与 unlockQuietly 的分工在幂等：release 按活动认账，定时任务、重试与人工补偿
     * 重复调用都不会把库存加两次；unlock 按数量回补，只给被单独取消的秒杀名额用。
     */
    private void releaseQuietly(SeckillActivity activity, int quantity) {
        try {
            goodsStockClient.release(buildStockRequest(activity, quantity));
        } catch (RuntimeException e) {
            log.error("圈量释放失败，需人工对账: activityId={} skuId={} quantity={}",
                    activity.getId(), activity.getSkuId(), quantity, e);
        }
    }

    /** 撤掉活动缓存：额度键与快照键一起删，只删一个会留下"能查到活动但抢不到"的半个现场 */
    private void evictCache(Long activityId) {
        try {
            stringRedisTemplate.delete(SeckillCacheKeys.stockKey(activityId));
            redisTemplate.delete(SeckillCacheKeys.snapshotKey(activityId));
        } catch (DataAccessException e) {
            log.warn("活动缓存清理失败，随 TTL 自然过期: activityId={}", activityId, e);
        }
    }

    /**
     * 回补圈量：失败只告警不抛错。
     * 这是补偿路径，再抛会把主流程的真实结果盖掉；库存差额留给对账兜底。
     *
     * <p>公开是给名额回补消费者用的：活动结束时额度键已摘掉，取消的名额还不回活动，
     * 但那份量当初就是从商品库存里圈走的，最后一步得还回货架，不然就永久少卖一件。
     */
    public void unlockQuietly(String tenantId, Long skuId, int quantity) {
        try {
            goodsStockClient.unlock(buildStockRequest(tenantId, skuId, quantity));
        } catch (RuntimeException e) {
            log.error("圈量回补失败，需人工对账: tenantId={} skuId={} quantity={}",
                    tenantId, skuId, quantity, e);
        }
    }

    /** 秒杀一场只动一个 SKU，明细单条 */
    private StockChangeRequest buildStockRequest(String tenantId, Long skuId, int quantity) {
        SkuQuantityItem item = new SkuQuantityItem();
        item.setSkuId(skuId);
        item.setQuantity(quantity);

        StockChangeRequest request = new StockChangeRequest();
        request.setTenantId(tenantId);
        request.setItems(List.of(item));
        return request;
    }

    /**
     * 圈量/释放的请求：比名额回补多一个 bizId。
     * 取活动 ID 而不用新生成的编号：商品侧靠它把台账对回一场活动，重放请求也才能命中同一条。
     */
    private StockChangeRequest buildStockRequest(SeckillActivity activity, int quantity) {
        StockChangeRequest request = buildStockRequest(activity.getTenantId(), activity.getSkuId(), quantity);
        request.setBizId(activity.getId());
        return request;
    }

    /** 活动行自带商品快照，字段取自扣减同一次 RPC 读回的 SKU 快照，之后不随商品改动回刷 */
    private SeckillActivity buildActivity(String tenantId, SeckillActivityCreateRequest request,
                                         SkuSnapshotVO goods) {
        SeckillActivity activity = new SeckillActivity();
        activity.setTenantId(tenantId);
        activity.setSpuId(goods.getSpuId());
        activity.setSkuId(goods.getSkuId());
        activity.setSkuCode(goods.getSkuCode());
        activity.setProductTitle(goods.getSpuTitle());
        activity.setSkuImage(goods.getImage());
        activity.setSpecs(goods.getSpecs());
        activity.setOriginalPrice(goods.getPrice());
        activity.setActivityName(request.getActivityName());
        activity.setSeckillPrice(request.getSeckillPrice());
        activity.setTotalStock(request.getTotalStock());
        activity.setPerUserLimit(PER_USER_LIMIT);
        // 先落待圈量：圈到量、预热成功之后才置为进行中，中间态对买家不可见
        activity.setStatus(STATUS_INIT);
        activity.setStartAt(request.getStartAt());
        activity.setEndAt(request.getEndAt());
        return activity;
    }

    private SeckillActivity requireTenantActivity(Long id, String tenantId) {
        SeckillActivity activity = activityMapper.selectById(id);
        // 跨租户与不存在同一应答：区分二者等于告诉试探者这个活动 ID 确实存在
        if (activity == null || !tenantId.equals(activity.getTenantId())) {
            throw new BizException(Code.PARAM_INVALID, "秒杀活动不存在");
        }
        return activity;
    }

    /** 剩余额度读不到按 0 给出：键不存在就是未预热或已过期，前端不必猜是哪种 */
    private int readStock(Long activityId) {
        return parseStock(stringRedisTemplate.opsForValue().get(SeckillCacheKeys.stockKey(activityId)));
    }

    private int parseStock(String raw) {
        if (raw == null) {
            return 0;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            log.warn("秒杀额度值异常，按 0 处理: raw={}", raw);
            return 0;
        }
    }

    private SeckillActivityVO toVO(SeckillActivity source) {
        SeckillActivityVO vo = new SeckillActivityVO();
        BeanUtils.copyProperties(source, vo);
        return vo;
    }
}
