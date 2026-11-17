package com.boatlay.promo.goods.controller;

import com.boatlay.promo.api.goods.dto.SkuSnapshotVO;
import com.boatlay.promo.api.goods.dto.SkuTenantQueryRequest;
import com.boatlay.promo.api.goods.dto.SkuTenantVO;
import com.boatlay.promo.api.goods.dto.StockChangeRequest;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.goods.service.SpuService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 服务间内部接口：SKU 库存的扣减、回补、圈量、释放与只读快照，调用方是订单与营销服务而非用户。
 * 网关只路由 /auth、/sys、/goods、/order、/marketing 五个前缀，/internal 外部访问 404，
 * 仅服务间直连（lb://promo-goods）可达；权限拦截器覆盖 /goods/**，此处不经过，也无需 @RequiresPerms。
 */
@Slf4j
@RestController
@RequestMapping("/internal")
@RequiredArgsConstructor
public class InternalStockController {

    private final SpuService spuService;

    /**
     * 下单扣减库存：明细整批处理。
     * 200    成功，data 为各 SKU 下单时快照
     * 400    参数非法、SKU 不存在、跨租户、商品不在售或库存不足
     */
    @PostMapping("/skus/stock-deduct")
    public Result<List<SkuSnapshotVO>> deduct(@Valid @RequestBody StockChangeRequest request) {
        return Result.ok(spuService.deductStock(request));
    }

    /**
     * 取消订单回补库存。
     * 200    成功
     * 400    参数非法或 SKU 不存在
     */
    @PostMapping("/skus/stock-restore")
    public Result<Void> restore(@Valid @RequestBody StockChangeRequest request) {
        spuService.restoreStock(request);
        return Result.ok();
    }

    /**
     * 活动圈量：营销服务建秒杀时把限量额度从商品划走，只减库存不计销量。
     * 200    成功
     * 400    参数非法、SKU 不存在、跨租户、商品不在售或库存不足
     */
    @PostMapping("/skus/stock-lock")
    public Result<Void> lock(@Valid @RequestBody StockChangeRequest request) {
        spuService.lockStock(request);
        return Result.ok();
    }

    /**
     * 活动结束或取消：把未售完的圈量额度还给商品。
     * 200    成功
     * 400    参数非法或 SKU 不存在
     */
    @PostMapping("/skus/stock-unlock")
    public Result<Void> unlock(@Valid @RequestBody StockChangeRequest request) {
        spuService.unlockStock(request);
        return Result.ok();
    }

    /**
     * 释放圈量：活动结束、取消或创建失败时按业务号把额度还给商品，重复调用不会重复加库存。
     * 与 stock-unlock 的区别在幂等：unlock 按数量回补、给单个名额用；release 按 bizId 认账、给整场额度用。
     * 200    成功（含已释放、无台账的历史活动）
     * 400    参数非法、缺少圈量业务号或 SKU 不存在
     */
    @PostMapping("/skus/stock-release")
    public Result<Void> release(@Valid @RequestBody StockChangeRequest request) {
        spuService.releaseStock(request);
        return Result.ok();
    }

    /**
     * SKU 只读快照：营销服务建秒杀活动前校验商品、取原价。
     * 200    成功，data 为 SKU 快照（quantity 恒为 0）
     * 400    SKU 不存在、跨租户或商品不在售
     */
    @GetMapping("/skus/{skuId}/snapshot")
    public Result<SkuSnapshotVO> snapshot(@PathVariable Long skuId, @RequestParam String tenantId) {
        return Result.ok(spuService.skuSnapshot(skuId, tenantId));
    }

    /**
     * 反查 SKU 归属：订单服务下单前跨租户取回这批 SKU 属于哪个商家、是否在售。
     * 恒 200，data 为命中的归属列表；不存在的 SKU 不出现在结果里，由调用方自行判缺哪个。
     */
    @PostMapping("/skus/tenants")
    public Result<List<SkuTenantVO>> resolveSkuTenants(@Valid @RequestBody SkuTenantQueryRequest request) {
        return Result.ok(spuService.resolveSkuTenants(request.getSkuIds()));
    }
}
