package com.boatlay.promo.marketing.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.boatlay.promo.api.goods.GoodsStockClient;
import com.boatlay.promo.api.goods.dto.SkuQuantityItem;
import com.boatlay.promo.api.goods.dto.SkuSnapshotVO;
import com.boatlay.promo.api.goods.dto.StockChangeRequest;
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
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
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

    /** 进行中：已圈量并预热 Redis，时间窗口内可抢 */
    private static final int STATUS_RUNNING = 1;

    /** 已结束：额度已释放，抢购入口拿不到键 */
    private static final int STATUS_FINISHED = 2;

    /** 每人限购件数：防重脚本按一人一名设计，当前不放开 */
    private static final int PER_USER_LIMIT = 1;

    private static final int MAX_PAGE_SIZE = 100;

    /** 活动键在结束时间之后的额外存活时间，给进行中的异步落单与结果查询留缓冲 */
    private static final Duration KEY_GRACE = Duration.ofDays(1);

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
     * 创建秒杀活动：校验让利 → 圈量 → 落库 → 预热 Redis。
     *
     * <p>圈量放在落库之前：圈不到量就没有活动可言，反过来做会留下一个没有额度的活动行。
     * 落库或预热失败都要把圈走的量还回去，否则这部分库存既买不到也抢不到，成了黑洞。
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

        lockStock(tenantId, request.getSkuId(), request.getTotalStock());

        SeckillActivity activity = buildActivity(tenantId, request, goods);
        try {
            activityMapper.insert(activity);
        } catch (DataAccessException e) {
            unlockQuietly(tenantId, request.getSkuId(), request.getTotalStock());
            throw e;
        }

        try {
            warmUp(activity);
        } catch (DataAccessException e) {
            // 额度没灌进 Redis 的活动一上线就会显示"已抢完"，宁可当场撤回也不留半个活动
            unlockQuietly(tenantId, request.getSkuId(), request.getTotalStock());
            activityMapper.deleteById(activity.getId());
            log.error("秒杀预热失败已回滚活动: activityId={} skuId={}", activity.getId(), activity.getSkuId(), e);
            throw new BizException(Code.SYSTEM_ERROR, "活动预热失败，请稍后重试");
        }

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
     * 活动详情：商家页与买家页共用，可见范围是本租户。
     * 剩余额度直接读 Redis——DB 记的是圈走多少，不是还剩多少。
     */
    public SeckillActivityVO detail(Long id, String tenantId) {
        SeckillActivityVO vo = toVO(requireTenantActivity(id, tenantId));
        vo.setAvailableStock(readStock(id));
        return vo;
    }

    /**
     * 结束活动：状态先落定，再摘额度键，最后把没卖完的量还给商品。
     *
     * <p>顺序与订单取消同一套取舍：DB 状态是事实源，Redis 额度与商品库存都是衍生数据，
     * 反过来先摘额度会出现"额度已删但活动仍在进行中"的窗口，用户照样能抢、抢完落不了单。
     * 摘键用 getAndDelete 一次原子取删：先 GET 再 DEL 之间被人抢走的量会让回补数偏大。
     * 快照与已抢名单不删，进行中的异步落单还要读快照，它们随 TTL 自然过期。
     */
    public void finish(Long id, String tenantId) {
        SeckillActivity activity = requireTenantActivity(id, tenantId);
        if (activity.getStatus() != STATUS_RUNNING) {
            throw new BizException(Code.PARAM_INVALID, "仅进行中的活动可以结束");
        }

        int rows = activityMapper.update(null, new LambdaUpdateWrapper<SeckillActivity>()
                .eq(SeckillActivity::getId, id)
                .eq(SeckillActivity::getStatus, STATUS_RUNNING)
                .set(SeckillActivity::getStatus, STATUS_FINISHED));
        if (rows == 0) {
            throw new BizException(Code.PARAM_INVALID, "活动状态已变更，请刷新后重试");
        }

        String remaining = stringRedisTemplate.opsForValue()
                .getAndDelete(SeckillCacheKeys.stockKey(id));
        int available = parseStock(remaining);
        if (available > 0) {
            unlockQuietly(activity.getTenantId(), activity.getSkuId(), available);
        }

        log.info("结束秒杀活动 activityId={} skuId={} 释放额度={} ",
                id, activity.getSkuId(), available);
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

    private void lockStock(String tenantId, Long skuId, int quantity) {
        Result<Void> result = goodsStockClient.lock(buildStockRequest(tenantId, skuId, quantity));
        if (result == null || result.getCode() != Code.SUCCESS.getCode()) {
            throw new BizException(Code.PARAM_INVALID,
                    result == null ? "商品库存服务无应答" : result.getMessage());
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
        activity.setStatus(STATUS_RUNNING);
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
