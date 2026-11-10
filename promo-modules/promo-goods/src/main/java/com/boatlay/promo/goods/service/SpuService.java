package com.boatlay.promo.goods.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.boatlay.promo.api.goods.dto.SkuQuantityItem;
import com.boatlay.promo.api.goods.dto.SkuSnapshotVO;
import com.boatlay.promo.api.goods.dto.SkuTenantVO;
import com.boatlay.promo.api.goods.dto.StockChangeRequest;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.PageResult;
import com.boatlay.promo.goods.dto.SkuItem;
import com.boatlay.promo.goods.dto.SkuStockRequest;
import com.boatlay.promo.goods.dto.SkuVO;
import com.boatlay.promo.goods.dto.SpuCreateRequest;
import com.boatlay.promo.goods.dto.SpuDetailVO;
import com.boatlay.promo.goods.dto.SpuPageQuery;
import com.boatlay.promo.goods.dto.SpuStatusRequest;
import com.boatlay.promo.goods.dto.SpuUpdateRequest;
import com.boatlay.promo.goods.dto.SpuVO;
import com.boatlay.promo.goods.dto.StorefrontSpuDetailVO;
import com.boatlay.promo.goods.dto.StorefrontSpuQuery;
import com.boatlay.promo.goods.dto.StorefrontSpuVO;
import com.boatlay.promo.goods.entity.Category;
import com.boatlay.promo.goods.entity.Sku;
import com.boatlay.promo.goods.entity.Spu;
import com.boatlay.promo.goods.entity.StockLockRecord;
import com.boatlay.promo.goods.mapper.CategoryMapper;
import com.boatlay.promo.goods.mapper.SkuMapper;
import com.boatlay.promo.goods.mapper.SpuMapper;
import com.boatlay.promo.goods.mapper.StockLockRecordMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 商品管理：SPU 聚合 SKU，冗余价格与库存为 SKU 汇总，列表查询免联表。
 * 租户由控制器从网关注入的 X-Tenant-Id 传入，商家后台的每个入口都按它过滤与写入，不兜底默认租户。
 * 类目是平台级共享的检索维度（全局一份、不属任何租户），商品只校验所选类目存在，不校验归属。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SpuService {

    /** 单页上限：防止调用方传超大 pageSize 变相拉全表 */
    private static final int MAX_PAGE_SIZE = 100;

    /** 单商品 SKU 上限：约束一次提交的规模，也保证编码查重的 IN 查询可控 */
    private static final int MAX_SKU_SIZE = 50;

    /** 圈量台账状态：已圈量（库存已从货架划走，活动期内对外的是 Redis 里那份额度） */
    private static final int LOCK_STATUS_LOCKED = 1;

    /** 圈量台账状态：已释放（额度过回货架，或本来就未曾圈成） */
    private static final int LOCK_STATUS_RELEASED = 2;

    private final SpuMapper spuMapper;

    private final SkuMapper skuMapper;

    private final CategoryMapper categoryMapper;

    private final StockLockRecordMapper lockRecordMapper;

    /**
     * 新增商品：SPU 与 SKU 同事务落库，任一步失败整体回滚。
     * 冗余价格取 SKU 最低价、库存取 SKU 合计，保存后列表即可直出。
     */
    @Transactional
    public Long create(String tenantId, SpuCreateRequest request) {
        requireCategory(request.getCategoryId());
        List<SkuItem> items = request.getSkus();
        requireSkuSize(items);
        requireSkuCodesUnique(tenantId, items, Set.of());

        Spu spu = new Spu();
        spu.setTenantId(tenantId);
        spu.setCategoryId(request.getCategoryId());
        spu.setTitle(request.getTitle());
        spu.setSubTitle(request.getSubTitle());
        spu.setMainImage(request.getMainImage());
        spu.setDetail(request.getDetail());
        spu.setPrice(items.stream().map(SkuItem::getPrice).min(BigDecimal::compareTo).orElse(BigDecimal.ZERO));
        spu.setStock(items.stream().mapToInt(SkuItem::getStock).sum());
        // 新建商品为草稿态，SKU 全部就位后由上架接口切换到在售
        spu.setStatus(0);
        spuMapper.insert(spu);

        for (SkuItem item : items) {
            skuMapper.insert(buildSku(tenantId, spu.getId(), item));
        }

        log.info("新增商品 spuId={} title={} skuCount={}", spu.getId(), spu.getTitle(), items.size());
        return spu.getId();
    }

    /**
     * 商品分页列表：先按租户圈定范围，类目 / 状态 / 标题关键字任选组合过滤，创建时间倒序。
     * 价格库存直接读冗余列，不联查 SKU。
     */
    public PageResult<SpuVO> page(String tenantId, SpuPageQuery query) {
        int pageNum = Math.max(query.getPageNum(), 1);
        int pageSize = Math.min(Math.max(query.getPageSize(), 1), MAX_PAGE_SIZE);

        LambdaQueryWrapper<Spu> wrapper = new LambdaQueryWrapper<Spu>()
                .eq(Spu::getTenantId, tenantId)
                .eq(query.getCategoryId() != null, Spu::getCategoryId, query.getCategoryId())
                .eq(query.getStatus() != null, Spu::getStatus, query.getStatus())
                .like(StringUtils.isNotBlank(query.getKeyword()),
                        Spu::getTitle, query.getKeyword())
                .orderByDesc(Spu::getCreatedAt);

        IPage<Spu> page = spuMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<SpuVO> records = page.getRecords().stream().map(this::toVO).toList();
        // 类目名一次批量回填，避免在循环里逐条查库
        Map<Long, String> categoryNames = categoryNameMap(
                records.stream().map(SpuVO::getCategoryId).toList());
        records.forEach(vo -> vo.setCategoryName(categoryNames.get(vo.getCategoryId())));

        log.info("商品分页查询 pageNum={} pageSize={} total={}", pageNum, pageSize, page.getTotal());
        return new PageResult<>(records, page.getTotal(), pageNum, pageSize);
    }

    /** 商品详情：SPU 全字段与 SKU 列表聚合返回，只限本租户的商品。 */
    public SpuDetailVO detail(String tenantId, Long id) {
        Spu spu = requireSpu(id, tenantId);
        List<SkuVO> skus = skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                        .eq(Sku::getSpuId, id)
                        // SKU 跟着所属 SPU 的租户走，上面那道校验过了这里就不必再叠一层
                        .eq(Sku::getTenantId, tenantId)
                        .orderByAsc(Sku::getId))
                .stream().map(this::toSkuVO).toList();

        SpuDetailVO vo = new SpuDetailVO();
        BeanUtils.copyProperties(spu, vo);
        vo.setSkus(skus);
        return vo;
    }

    /**
     * C 端商城列表：跨租户浏览所有商家的在售商品，只固定 spu.status = 1，不叠加租户条件。
     *
     * <p>与商家后台的 page() 是两套口径：那里按 X-Tenant-Id 圈范围，这里要放开让买家逛遍全场，
     * 但下架商品绝不能漏进来——所以 status 由服务端钉死为 1，不接受前端传值。
     * 商家维度用可选的 tenantId 过滤（前端点进某家店铺时用），关键字走标题模糊。
     * SKU 停用维度这里不逐条筛：当前没有停用单个 SKU 的写入路径，上下架都在 SPU 这一层，
     * 由 spu.status 挡住已足够；真正的在售 SKU 过滤放在详情里。
     */
    public PageResult<StorefrontSpuVO> storefrontPage(StorefrontSpuQuery query) {
        int pageNum = Math.max(query.getPageNum(), 1);
        int pageSize = Math.min(Math.max(query.getPageSize(), 1), MAX_PAGE_SIZE);

        LambdaQueryWrapper<Spu> wrapper = new LambdaQueryWrapper<Spu>()
                .eq(Spu::getStatus, 1)
                .like(StringUtils.isNotBlank(query.getKeyword()), Spu::getTitle, query.getKeyword())
                .eq(StringUtils.isNotBlank(query.getTenantId()), Spu::getTenantId, query.getTenantId())
                // 类目已全局唯一，按 categoryId 精确筛选（不含子类目），与商家后台 spuPage 同口径
                .eq(query.getCategoryId() != null, Spu::getCategoryId, query.getCategoryId())
                .orderByDesc(Spu::getCreatedAt);

        IPage<Spu> page = spuMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<StorefrontSpuVO> records = page.getRecords().stream().map(this::toStorefrontVO).toList();
        // 类目名一次批量回填，C 端卡片据此显示类目而不仅是数字 ID
        Map<Long, String> categoryNames = categoryNameMap(
                records.stream().map(StorefrontSpuVO::getCategoryId).toList());
        records.forEach(vo -> vo.setCategoryName(categoryNames.get(vo.getCategoryId())));

        log.info("C端商城分页 keyword={} tenantId={} categoryId={} pageNum={} pageSize={} total={}",
                query.getKeyword(), query.getTenantId(), query.getCategoryId(), pageNum, pageSize, page.getTotal());
        return new PageResult<>(records, page.getTotal(), pageNum, pageSize);
    }

    /**
     * C 端商品详情：跨租户只读，只放行在售商品。
     *
     * <p>不带租户校验，改由 status 把关：下架、草稿或根本不存在，一律回"商品不存在"，
     * 免得拿这句差异去探测别人名下有哪些下架商品。SKU 只回在售的，停用的规格不给买家看。
     */
    public StorefrontSpuDetailVO storefrontDetail(Long id) {
        Spu spu = requireSpu(id);
        if (spu.getStatus() == null || spu.getStatus() != 1) {
            throw new BizException(Code.PARAM_INVALID, "商品不存在");
        }
        List<SkuVO> skus = skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                        .eq(Sku::getSpuId, id)
                        .eq(Sku::getStatus, 1)
                        .orderByAsc(Sku::getId))
                .stream().map(this::toSkuVO).toList();

        StorefrontSpuDetailVO vo = new StorefrontSpuDetailVO();
        BeanUtils.copyProperties(spu, vo);
        vo.setSkus(skus);
        return vo;
    }

    /**
     * 修改商品：基础字段直接更新；SKU 列表非空时按整体同步处理，
     * 同步后重算冗余汇总，与详情、列表的展示口径保持一致。
     */
    @Transactional
    public void update(String tenantId, Long id, SpuUpdateRequest request) {
        Spu spu = requireSpu(id, tenantId);
        requireCategory(request.getCategoryId());

        spu.setCategoryId(request.getCategoryId());
        spu.setTitle(request.getTitle());
        spu.setSubTitle(request.getSubTitle());
        spu.setMainImage(request.getMainImage());
        spu.setDetail(request.getDetail());

        if (request.getSkus() != null) {
            syncSkus(tenantId, id, request.getSkus());
            refreshSummary(spu);
        }
        spuMapper.updateById(spu);

        log.info("修改商品 spuId={} title={}", id, spu.getTitle());
    }

    /** 上下架状态流转：请求只接受 1 上架与 2 下架，草稿态由创建流程进入。 */
    public void updateStatus(String tenantId, Long id, SpuStatusRequest request) {
        Spu spu = requireSpu(id, tenantId);
        spu.setStatus(Integer.valueOf(request.getStatus()));
        spuMapper.updateById(spu);

        log.info("商品状态变更 spuId={} status={}", id, request.getStatus());
    }

    /** 删除商品：上架中先下架，删除后级联清理 SKU。 */
    @Transactional
    public void delete(String tenantId, Long id) {
        Spu spu = requireSpu(id, tenantId);
        if (spu.getStatus() == 1) {
            throw new BizException(Code.PARAM_INVALID, "商品处于上架中，请先下架再删除");
        }
        spuMapper.deleteById(id);
        skuMapper.delete(new LambdaQueryWrapper<Sku>().eq(Sku::getSpuId, id));

        log.info("删除商品 spuId={} title={}", id, spu.getTitle());
    }

    /** 调整 SKU 库存：覆盖式设置目标值，同时刷新所属 SPU 的库存汇总，只限本租户的 SKU。 */
    @Transactional
    public void adjustStock(String tenantId, Long skuId, SkuStockRequest request) {
        Sku sku = skuMapper.selectById(skuId);
        if (sku == null) {
            throw new BizException(Code.PARAM_INVALID, "SKU 不存在");
        }
        // 跨租户同样答"SKU 不存在"，不给拿别人 SKU 的 ID 来改库存的确认信号
        if (!Objects.equals(sku.getTenantId(), tenantId)) {
            throw new BizException(Code.PARAM_INVALID, "SKU 不存在");
        }
        sku.setStock(request.getStock());
        skuMapper.updateById(sku);

        Spu spu = requireSpu(sku.getSpuId(), tenantId);
        refreshSummary(spu);
        spuMapper.updateById(spu);

        log.info("调整库存 skuId={} stock={} spuId={}", skuId, request.getStock(), spu.getId());
    }

    /**
     * 下单扣减库存：订单服务经内部接口调用，明细整批成功或整批失败。
     * 扣减同时累加销量，在售状态与租户归属逐条校验；
     * 返回扣减口径的商品快照，订单服务凭它落订单项，不必再查一次商品。
     */
    @Transactional
    public List<SkuSnapshotVO> deductStock(StockChangeRequest request) {
        return changeStock(request, StockOp.DEDUCT);
    }

    /** 取消订单回补库存：与扣减对称，冲回销量时兜底不为负。 */
    @Transactional
    public void restoreStock(StockChangeRequest request) {
        changeStock(request, StockOp.RESTORE);
    }

    /**
     * 活动圈量：把限量活动的库存从商品里划走，只减库存不计销量。
     * 秒杀额度不是真实成交，计进销量会让商品页销量虚高，活动结束时也无从冲销。
     *
     * <p>按 (bizId, skuId) 幂等：先落台账再扣库存，两者同一事务，所以“有台账”就等于“扣过”。
     * 重复请求（重试、崩溃后的补偿重放）命中台账直接返回，不会把同一场活动圈两次。
     */
    @Transactional
    public void lockStock(StockChangeRequest request) {
        Long bizId = requireBizId(request);
        Long skuId = requireSingleSkuId(request);
        Long locked = lockRecordMapper.selectCount(lockRecordQuery(bizId, skuId));
        if (locked != null && locked > 0) {
            log.info("圈量请求重复，已按幂等返回 bizId={} skuId={}", bizId, skuId);
            return;
        }

        StockLockRecord record = new StockLockRecord();
        record.setTenantId(request.getTenantId());
        record.setSkuId(skuId);
        record.setBizId(bizId);
        record.setQuantity(request.getItems().get(0).getQuantity());
        record.setStatus(LOCK_STATUS_LOCKED);
        // 并发重放会撞 uk_biz_sku：异常把整事务滚掉，库存一笔不动，重试时命中上面的幂等分支
        lockRecordMapper.insert(record);

        changeStock(request, StockOp.LOCK);
    }

    /**
     * 活动结束或创建失败：把额度还给商品，同样不动销量。
     *
     * <p>按 bizId 幂等：台账已释放直接返回，重复调用不会把库存加两次。
     * 台账不存在说明活动建于本表上线之前（或调用方未传业务号），仍按数量还回去并记 warn——
     * 宁可在日志里多一条可疑记录，也不能让这部分库存永远挂在活动外面。
     */
    @Transactional
    public void releaseStock(StockChangeRequest request) {
        Long bizId = requireBizId(request);
        Long skuId = requireSingleSkuId(request);
        StockLockRecord record = lockRecordMapper.selectOne(lockRecordQuery(bizId, skuId));
        if (record != null && record.getStatus() != null && record.getStatus() == LOCK_STATUS_RELEASED) {
            log.info("圈量已释放过，按幂等返回 bizId={} skuId={}", bizId, skuId);
            return;
        }

        if (record == null) {
            log.warn("未找到圈量台账，按请求数量直接回补 bizId={} skuId={}", bizId, skuId);
        } else {
            int rows = lockRecordMapper.update(null, new LambdaUpdateWrapper<StockLockRecord>()
                    .eq(StockLockRecord::getId, record.getId())
                    .eq(StockLockRecord::getStatus, LOCK_STATUS_LOCKED)
                    .set(StockLockRecord::getStatus, LOCK_STATUS_RELEASED));
            if (rows == 0) {
                // 另一路刚把台账推到已释放，它也会加库存，这里不再重复
                log.info("圈量释放已被并发完成 bizId={} skuId={}", bizId, skuId);
                return;
            }
        }

        changeStock(request, StockOp.UNLOCK);
    }

    /**
     * 把单个名额还回货架，不动销量也不动台账。
     * 活动已结束、额度键已被摘走时，取消的秒杀单名额走这里——那份量当初是从货架上圈走的，
     * 活动散了再没有下一场来接，不还回去就是永久少卖一件。
     */
    @Transactional
    public void unlockStock(StockChangeRequest request) {
        changeStock(request, StockOp.UNLOCK);
    }

    /**
     * SKU 只读快照：供营销服务建秒杀活动时校验商品与取原价，不动库存、不计销量。
     * 校验口径与扣减一致（归属租户 + SPU/SKU 都在售），两边拿到的标题、规格、价格不会分叉。
     */
    public SkuSnapshotVO skuSnapshot(Long skuId, String tenantId) {
        Sku sku = skuMapper.selectById(skuId);
        if (sku == null) {
            throw new BizException(Code.PARAM_INVALID, "SKU 不存在");
        }
        if (!sku.getTenantId().equals(tenantId)) {
            throw new BizException(Code.PARAM_INVALID, "SKU 不属于该租户：" + sku.getSkuCode());
        }
        // SKU 的租户已经校过，SPU 只能按同一个租户取：租户不同步的商品根本不该被看见
        Spu spu = requireSpu(sku.getSpuId(), tenantId);
        if (spu.getStatus() != 1 || sku.getStatus() != 1) {
            throw new BizException(Code.PARAM_INVALID, "商品不在售，无法参加秒杀：" + spu.getTitle());
        }
        return buildSnapshot(sku, spu, 0);
    }

    /**
     * 反查 SKU 归属：下单前供订单服务跨租户取回这批 SKU 各属于哪个商家、是否在售。
     *
     * <p>平台商城下买家的租户和被买商品的租户不是一回事，扣库存、落单都得按商家租户走，
     * 而商家租户只能由商品侧给出。这里不加任何租户条件，本就是全平台按 skuId 反查。
     * 查不到的 SKU 直接不出现在结果里、也不报错——缺哪个、是不是跨了商家，交给调用方比对判定，
     * 免得商品服务凭"缺 SKU"这一件事替订单业务下了结论。
     */
    public List<SkuTenantVO> resolveSkuTenants(List<Long> skuIds) {
        if (skuIds == null || skuIds.isEmpty()) {
            return List.of();
        }
        List<Sku> skus = skuMapper.selectList(new LambdaQueryWrapper<Sku>().in(Sku::getId, skuIds));
        if (skus.isEmpty()) {
            return List.of();
        }
        Set<Long> spuIds = skus.stream().map(Sku::getSpuId).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<Long, Spu> spuMap = spuMapper.selectList(new LambdaQueryWrapper<Spu>().in(Spu::getId, spuIds))
                .stream().collect(Collectors.toMap(Spu::getId, spu -> spu));

        List<SkuTenantVO> result = new ArrayList<>(skus.size());
        for (Sku sku : skus) {
            Spu spu = spuMap.get(sku.getSpuId());
            if (spu == null) {
                // SKU 指向的 SPU 都读不到，属脏数据；按不存在跳过，让调用方据缺失量判"商品不存在"
                continue;
            }
            SkuTenantVO vo = new SkuTenantVO();
            vo.setSkuId(sku.getId());
            vo.setTenantId(sku.getTenantId());
            vo.setSpuStatus(spu.getStatus());
            vo.setSkuStatus(sku.getStatus());
            result.add(vo);
        }
        log.info("反查SKU归属 请求={} 命中={}", skuIds.size(), result.size());
        return result;
    }

    /**
     * 库存变更落地：逐条条件更新，从库存取数的动作带上 stock >= quantity 的守卫，
     * 影响行数为 0 即库存被并发订走，直接失败让整批事务回滚，杜绝超卖。
     * 数量是校验过的正整数，拼进 SQL 不存在注入风险。
     */
    private List<SkuSnapshotVO> changeStock(StockChangeRequest request, StockOp op) {
        List<SkuQuantityItem> items = request.getItems();
        if (items.size() > MAX_SKU_SIZE) {
            throw new BizException(Code.PARAM_INVALID, "单次库存变更的 SKU 不能超过 " + MAX_SKU_SIZE + " 条");
        }

        List<SkuSnapshotVO> snapshots = new ArrayList<>();
        Set<Long> spuIds = new LinkedHashSet<>();
        for (SkuQuantityItem item : items) {
            int quantity = item.getQuantity();
            Sku sku = skuMapper.selectById(item.getSkuId());
            if (sku == null) {
                throw new BizException(Code.PARAM_INVALID, "SKU 不存在");
            }
            if (!sku.getTenantId().equals(request.getTenantId())) {
                throw new BizException(Code.PARAM_INVALID, "SKU 不属于该租户：" + sku.getSkuCode());
            }

            Spu spu = null;
            if (op.fromStock) {
                spu = requireSpu(sku.getSpuId());
                if (spu.getStatus() != 1) {
                    throw new BizException(Code.PARAM_INVALID, "商品不在售，无法" + op.scene + "：" + spu.getTitle());
                }
            }

            String delta = switch (op) {
                case DEDUCT -> "stock = stock - " + quantity + ", sales = sales + " + quantity;
                case RESTORE -> "stock = stock + " + quantity + ", sales = GREATEST(sales - " + quantity + ", 0)";
                case LOCK -> "stock = stock - " + quantity;
                case UNLOCK -> "stock = stock + " + quantity;
            };
            int rows = skuMapper.update(null, new LambdaUpdateWrapper<Sku>()
                    .eq(Sku::getId, sku.getId())
                    .ge(op.fromStock, Sku::getStock, quantity)
                    .setSql(delta));
            if (rows == 0) {
                throw new BizException(Code.PARAM_INVALID, "SKU 库存不足：" + sku.getSkuCode());
            }
            spuIds.add(sku.getSpuId());

            if (op.withSnapshot) {
                snapshots.add(buildSnapshot(sku, spu, quantity));
            }
        }

        // SPU 的库存是 SKU 汇总冗余，明细动过就要跟着重算
        for (Long spuId : spuIds) {
            Spu spu = requireSpu(spuId);
            refreshSummary(spu);
            spuMapper.updateById(spu);
        }

        log.info("库存变更 tenantId={} op={} skuCount={} spuCount={}",
                request.getTenantId(), op.label, items.size(), spuIds.size());
        return snapshots;
    }

    /** 圈量与释放必须能对回一场活动，缺了业务号就建不了台账，也无从判重 */
    private Long requireBizId(StockChangeRequest request) {
        if (request.getBizId() == null) {
            throw new BizException(Code.PARAM_INVALID, "缺少圈量业务号");
        }
        return request.getBizId();
    }

    /** 台账粒度是一场活动一个 SKU：明细里混多个 SKU 就分不清该给哪一行记账 */
    private Long requireSingleSkuId(StockChangeRequest request) {
        if (request.getItems() == null || request.getItems().size() != 1
                || request.getItems().get(0).getSkuId() == null) {
            throw new BizException(Code.PARAM_INVALID, "圈量与释放一次只能针对一个 SKU");
        }
        return request.getItems().get(0).getSkuId();
    }

    private LambdaQueryWrapper<StockLockRecord> lockRecordQuery(Long bizId, Long skuId) {
        return new LambdaQueryWrapper<StockLockRecord>()
                .eq(StockLockRecord::getBizId, bizId)
                .eq(StockLockRecord::getSkuId, skuId);
    }

    /**
     * 库存变更动作：订单口径计销量，活动口径只圈量。
     * fromStock 决定库存方向与不足守卫，withSnapshot 只在下单时需要快照落订单项。
     */
    private enum StockOp {
        DEDUCT(true, true, "扣减", "下单"),
        RESTORE(false, false, "回补", "回补"),
        LOCK(true, false, "圈量", "参加秒杀"),
        UNLOCK(false, false, "释放", "释放");

        private final boolean fromStock;
        private final boolean withSnapshot;
        private final String label;
        private final String scene;

        StockOp(boolean fromStock, boolean withSnapshot, String label, String scene) {
            this.fromStock = fromStock;
            this.withSnapshot = withSnapshot;
            this.label = label;
            this.scene = scene;
        }
    }

    /** 快照取自扣减同一条链路上已读到的 SKU 与 SPU，不额外发查询；只读快照的 quantity 恒为 0 */
    private SkuSnapshotVO buildSnapshot(Sku sku, Spu spu, int quantity) {
        SkuSnapshotVO snapshot = new SkuSnapshotVO();
        snapshot.setSkuId(sku.getId());
        snapshot.setSpuId(sku.getSpuId());
        snapshot.setSkuCode(sku.getSkuCode());
        snapshot.setSpuTitle(spu.getTitle());
        snapshot.setImage(sku.getImage());
        snapshot.setSpecs(sku.getSpecs());
        snapshot.setPrice(sku.getPrice());
        snapshot.setQuantity(quantity);
        return snapshot;
    }

    private Spu requireSpu(Long id) {
        Spu spu = spuMapper.selectById(id);
        if (spu == null) {
            throw new BizException(Code.PARAM_INVALID, "商品不存在");
        }
        return spu;
    }

    /**
     * 按租户取商品：别人的商品一律答"商品不存在"，与 SKU 快照、库存变更同一口径。
     * 不能回"无权访问"——那等于承认这个 ID 在别的租户真实存在，商品 ID 是雪花号，
     * 猜不出来但能验；后台列表拿到全量 ID 时，这句差异就成了跨租户越权的确认手段。
     */
    private Spu requireSpu(Long id, String tenantId) {
        Spu spu = requireSpu(id);
        if (!Objects.equals(spu.getTenantId(), tenantId)) {
            throw new BizException(Code.PARAM_INVALID, "商品不存在");
        }
        return spu;
    }

    /**
     * 类目存在性校验：类目是平台级共享的检索维度，全局唯一一份，商家只能选用不能自建。
     * 因此这里只校验类目 ID 真存在，不再比对归属——跨租户挂同一个类目是设计允许的。
     * 查不到就抛"类目不存在"，避免用不同措辞暴露这个 ID 是不是别人的。
     */
    private void requireCategory(Long categoryId) {
        Category category = categoryMapper.selectById(categoryId);
        if (category == null) {
            throw new BizException(Code.PARAM_INVALID, "类目不存在");
        }
    }

    /**
     * 批量回填类目名：列表/商城页拿到 categoryId 只是数字，前端卡片要显示"手机通讯"这样的名字。
     * 一次按 ID 段查全类目映射，绝不在循环里逐条查库；categoryId 为空的历史数据自然跳过。
     */
    private Map<Long, String> categoryNameMap(List<Long> categoryIds) {
        Set<Long> ids = categoryIds.stream().filter(Objects::nonNull).collect(Collectors.toSet());
        // 用 HashMap 而非 Map.of()：后者是 ImmutableCollections，get(null) 会抛 NPE，
        // 而历史商品可能没有 categoryId，回填时按 null 取值要安全
        Map<Long, String> nameMap = new HashMap<>();
        if (ids.isEmpty()) {
            return nameMap;
        }
        categoryMapper.selectBatchIds(ids).forEach(c -> nameMap.put(c.getId(), c.getName()));
        return nameMap;
    }

    private void requireSkuSize(List<SkuItem> items) {
        if (items.size() > MAX_SKU_SIZE) {
            throw new BizException(Code.PARAM_INVALID, "单商品 SKU 数量不能超过 " + MAX_SKU_SIZE + " 条");
        }
    }

    /** SKU 编码唯一性：请求内去重与库内占用两步校验，库内查重只看本租户，更新时排除仍保留的既有 SKU */
    private void requireSkuCodesUnique(String tenantId, List<SkuItem> items, Set<Long> excludeIds) {
        Set<String> codes = items.stream().map(SkuItem::getSkuCode).collect(Collectors.toSet());
        if (codes.size() != items.size()) {
            throw new BizException(Code.PARAM_INVALID, "SKU 编码在请求内重复");
        }
        Long exists = skuMapper.selectCount(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getTenantId, tenantId)
                .in(Sku::getSkuCode, codes)
                .notIn(!excludeIds.isEmpty(), Sku::getId, excludeIds));
        if (exists > 0) {
            throw new BizException(Code.PARAM_INVALID, "SKU 编码已存在");
        }
    }

    /**
     * SKU 整体同步：带 id 更新、无 id 新增、库中缺席的删除。
     * 保留既有 SKU 的 id 与销量，避免订单引用失联、销量被清零。
     */
    private void syncSkus(String tenantId, Long spuId, List<SkuItem> items) {
        requireSkuSize(items);
        Set<Long> keepIds = items.stream().map(SkuItem::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        requireSkuCodesUnique(tenantId, items, keepIds);

        List<Sku> existing = skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getSpuId, spuId));
        Map<Long, Sku> existingMap = existing.stream()
                .collect(Collectors.toMap(Sku::getId, sku -> sku));

        for (SkuItem item : items) {
            if (item.getId() != null && !existingMap.containsKey(item.getId())) {
                throw new BizException(Code.PARAM_INVALID, "SKU 不存在或不属于该商品");
            }
        }
        for (SkuItem item : items) {
            if (item.getId() == null) {
                skuMapper.insert(buildSku(tenantId, spuId, item));
                continue;
            }
            Sku sku = existingMap.get(item.getId());
            sku.setSkuCode(item.getSkuCode());
            sku.setSpecs(item.getSpecs());
            sku.setPrice(item.getPrice());
            sku.setStock(item.getStock());
            sku.setImage(item.getImage());
            skuMapper.updateById(sku);
        }

        List<Long> removeIds = existing.stream().map(Sku::getId)
                .filter(skuId -> !keepIds.contains(skuId)).toList();
        if (!removeIds.isEmpty()) {
            skuMapper.deleteBatchIds(removeIds);
        }
    }

    private Sku buildSku(String tenantId, Long spuId, SkuItem item) {
        Sku sku = new Sku();
        sku.setTenantId(tenantId);
        sku.setSpuId(spuId);
        sku.setSkuCode(item.getSkuCode());
        sku.setSpecs(item.getSpecs());
        sku.setPrice(item.getPrice());
        sku.setStock(item.getStock());
        sku.setSales(0);
        sku.setImage(item.getImage());
        sku.setStatus(1);
        return sku;
    }

    /** 重算冗余汇总：价格取 SKU 最低价、库存取合计，SKU 变更后必须跟随刷新 */
    private void refreshSummary(Spu spu) {
        List<Sku> skus = skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getSpuId, spu.getId()));
        skus.stream().map(Sku::getPrice).min(BigDecimal::compareTo).ifPresent(spu::setPrice);
        spu.setStock(skus.stream().mapToInt(Sku::getStock).sum());
    }

    private SpuVO toVO(Spu source) {
        SpuVO vo = new SpuVO();
        BeanUtils.copyProperties(source, vo);
        return vo;
    }

    private StorefrontSpuVO toStorefrontVO(Spu source) {
        StorefrontSpuVO vo = new StorefrontSpuVO();
        BeanUtils.copyProperties(source, vo);
        return vo;
    }

    private SkuVO toSkuVO(Sku source) {
        SkuVO vo = new SkuVO();
        BeanUtils.copyProperties(source, vo);
        return vo;
    }
}
