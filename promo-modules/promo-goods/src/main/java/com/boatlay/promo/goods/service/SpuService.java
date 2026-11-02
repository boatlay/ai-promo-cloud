package com.boatlay.promo.goods.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.boatlay.promo.api.goods.dto.SkuQuantityItem;
import com.boatlay.promo.api.goods.dto.SkuSnapshotVO;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 商品管理：SPU 聚合 SKU，冗余价格与库存为 SKU 汇总，列表查询免联表。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SpuService {

    /** 单页上限：防止调用方传超大 pageSize 变相拉全表 */
    private static final int MAX_PAGE_SIZE = 100;

    /** 单商品 SKU 上限：约束一次提交的规模，也保证编码查重的 IN 查询可控 */
    private static final int MAX_SKU_SIZE = 50;

    /** 多租户注册流程未开放，当前仅存在默认租户，与系统服务同一取值 */
    private static final String DEFAULT_TENANT_ID = "tenant_default";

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
    public Long create(SpuCreateRequest request) {
        requireCategory(request.getCategoryId());
        List<SkuItem> items = request.getSkus();
        requireSkuSize(items);
        requireSkuCodesUnique(items, Set.of());

        Spu spu = new Spu();
        spu.setTenantId(DEFAULT_TENANT_ID);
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
            skuMapper.insert(buildSku(spu.getId(), item));
        }

        log.info("新增商品 spuId={} title={} skuCount={}", spu.getId(), spu.getTitle(), items.size());
        return spu.getId();
    }

    /**
     * 商品分页列表：类目 / 状态 / 标题关键字任选组合过滤，创建时间倒序。
     * 价格库存直接读冗余列，不联查 SKU。
     */
    public PageResult<SpuVO> page(SpuPageQuery query) {
        int pageNum = Math.max(query.getPageNum(), 1);
        int pageSize = Math.min(Math.max(query.getPageSize(), 1), MAX_PAGE_SIZE);

        LambdaQueryWrapper<Spu> wrapper = new LambdaQueryWrapper<Spu>()
                .eq(query.getCategoryId() != null, Spu::getCategoryId, query.getCategoryId())
                .eq(query.getStatus() != null, Spu::getStatus, query.getStatus())
                .like(StringUtils.isNotBlank(query.getKeyword()),
                        Spu::getTitle, query.getKeyword())
                .orderByDesc(Spu::getCreatedAt);

        IPage<Spu> page = spuMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<SpuVO> records = page.getRecords().stream().map(this::toVO).toList();

        log.info("商品分页查询 pageNum={} pageSize={} total={}", pageNum, pageSize, page.getTotal());
        return new PageResult<>(records, page.getTotal(), pageNum, pageSize);
    }

    /** 商品详情：SPU 全字段与 SKU 列表聚合返回。 */
    public SpuDetailVO detail(Long id) {
        Spu spu = requireSpu(id);
        List<SkuVO> skus = skuMapper.selectList(new LambdaQueryWrapper<Sku>()
                        .eq(Sku::getSpuId, id)
                        .orderByAsc(Sku::getId))
                .stream().map(this::toSkuVO).toList();

        SpuDetailVO vo = new SpuDetailVO();
        BeanUtils.copyProperties(spu, vo);
        vo.setSkus(skus);
        return vo;
    }

    /**
     * 修改商品：基础字段直接更新；SKU 列表非空时按整体同步处理，
     * 同步后重算冗余汇总，与详情、列表的展示口径保持一致。
     */
    @Transactional
    public void update(Long id, SpuUpdateRequest request) {
        Spu spu = requireSpu(id);
        requireCategory(request.getCategoryId());

        spu.setCategoryId(request.getCategoryId());
        spu.setTitle(request.getTitle());
        spu.setSubTitle(request.getSubTitle());
        spu.setMainImage(request.getMainImage());
        spu.setDetail(request.getDetail());

        if (request.getSkus() != null) {
            syncSkus(id, request.getSkus());
            refreshSummary(spu);
        }
        spuMapper.updateById(spu);

        log.info("修改商品 spuId={} title={}", id, spu.getTitle());
    }

    /** 上下架状态流转：请求只接受 1 上架与 2 下架，草稿态由创建流程进入。 */
    public void updateStatus(Long id, SpuStatusRequest request) {
        Spu spu = requireSpu(id);
        spu.setStatus(Integer.valueOf(request.getStatus()));
        spuMapper.updateById(spu);

        log.info("商品状态变更 spuId={} status={}", id, request.getStatus());
    }

    /** 删除商品：上架中先下架，删除后级联清理 SKU。 */
    @Transactional
    public void delete(Long id) {
        Spu spu = requireSpu(id);
        if (spu.getStatus() == 1) {
            throw new BizException(Code.PARAM_INVALID, "商品处于上架中，请先下架再删除");
        }
        spuMapper.deleteById(id);
        skuMapper.delete(new LambdaQueryWrapper<Sku>().eq(Sku::getSpuId, id));

        log.info("删除商品 spuId={} title={}", id, spu.getTitle());
    }

    /** 调整 SKU 库存：覆盖式设置目标值，同时刷新所属 SPU 的库存汇总。 */
    @Transactional
    public void adjustStock(Long skuId, SkuStockRequest request) {
        Sku sku = skuMapper.selectById(skuId);
        if (sku == null) {
            throw new BizException(Code.PARAM_INVALID, "SKU 不存在");
        }
        sku.setStock(request.getStock());
        skuMapper.updateById(sku);

        Spu spu = requireSpu(sku.getSpuId());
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
        Spu spu = requireSpu(sku.getSpuId());
        if (spu.getStatus() != 1 || sku.getStatus() != 1) {
            throw new BizException(Code.PARAM_INVALID, "商品不在售，无法参加秒杀：" + spu.getTitle());
        }
        return buildSnapshot(sku, spu, 0);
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

    private void requireCategory(Long categoryId) {
        if (categoryMapper.selectById(categoryId) == null) {
            throw new BizException(Code.PARAM_INVALID, "类目不存在");
        }
    }

    private void requireSkuSize(List<SkuItem> items) {
        if (items.size() > MAX_SKU_SIZE) {
            throw new BizException(Code.PARAM_INVALID, "单商品 SKU 数量不能超过 " + MAX_SKU_SIZE + " 条");
        }
    }

    /** SKU 编码唯一性：请求内去重与库内占用两步校验，更新时排除仍保留的既有 SKU */
    private void requireSkuCodesUnique(List<SkuItem> items, Set<Long> excludeIds) {
        Set<String> codes = items.stream().map(SkuItem::getSkuCode).collect(Collectors.toSet());
        if (codes.size() != items.size()) {
            throw new BizException(Code.PARAM_INVALID, "SKU 编码在请求内重复");
        }
        Long exists = skuMapper.selectCount(new LambdaQueryWrapper<Sku>()
                .eq(Sku::getTenantId, DEFAULT_TENANT_ID)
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
    private void syncSkus(Long spuId, List<SkuItem> items) {
        requireSkuSize(items);
        Set<Long> keepIds = items.stream().map(SkuItem::getId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        requireSkuCodesUnique(items, keepIds);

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
                skuMapper.insert(buildSku(spuId, item));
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

    private Sku buildSku(Long spuId, SkuItem item) {
        Sku sku = new Sku();
        sku.setTenantId(DEFAULT_TENANT_ID);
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

    private SkuVO toSkuVO(Sku source) {
        SkuVO vo = new SkuVO();
        BeanUtils.copyProperties(source, vo);
        return vo;
    }
}
