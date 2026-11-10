package com.boatlay.promo.api.goods;

import com.boatlay.promo.api.goods.dto.SkuSnapshotVO;
import com.boatlay.promo.api.goods.dto.SkuTenantQueryRequest;
import com.boatlay.promo.api.goods.dto.SkuTenantVO;
import com.boatlay.promo.api.goods.dto.StockChangeRequest;
import com.boatlay.promo.common.core.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 商品服务库存客户端：SKU 库存变更的唯一入口。
 * 订单服务用它扣减与回补，营销服务用它圈量与释放秒杀额度。
 * 服务间直连（lb://promo-goods），对应 goods 的内部接口，网关无该前缀路由、外部不可达。
 * 库存只能由商品服务自己改，订单与营销都不跨库写 goods_sku，服务边界才不会被打穿。
 */
@FeignClient(name = "promo-goods", path = "/internal")
public interface GoodsStockClient {

    /**
     * 下单扣减库存：明细整批成功或整批失败，任一条库存不足即整体回滚。
     * 400 表示 SKU 不存在、跨租户、商品非上架或库存不足，调用方据 code 判定下单失败。
     * 成功时 data 为各 SKU 下单时的快照（标题、规格、价格），订单服务直接落订单项，
     * 免去先查后扣的窗口期——价格若在这几毫秒被改动，扣减与快照也不会各说各话。
     */
    @PostMapping("/skus/stock-deduct")
    Result<List<SkuSnapshotVO>> deduct(@RequestBody StockChangeRequest request);

    /**
     * 取消订单回补库存：与扣减对称，同时冲回已计销量。
     */
    @PostMapping("/skus/stock-restore")
    Result<Void> restore(@RequestBody StockChangeRequest request);

    /**
     * SKU 只读快照：营销服务建秒杀活动前校验商品归属与在售状态、取原价比对秒杀价。
     * 不扣库存也不计销量，quantity 恒为 0；字段口径与扣减返回的快照完全一致。
     * 400 表示 SKU 不存在、跨租户或商品不在售。
     */
    @GetMapping("/skus/{skuId}/snapshot")
    Result<SkuSnapshotVO> snapshot(@PathVariable("skuId") Long skuId, @RequestParam("tenantId") String tenantId);

    /**
     * 反查 SKU 归属：下单前订单服务跨租户取回这批 SKU 各属于哪个商家、是否在售。
     * 平台商城下买家租户与被买商品租户不是一回事，扣库存、落单都要按商家租户走。
     * 恒 200，data 为命中的归属列表；不存在的 SKU 不出现在结果里（不报错，由调用方判缺哪个）。
     */
    @PostMapping("/skus/tenants")
    Result<List<SkuTenantVO>> resolveSkuTenants(@RequestBody SkuTenantQueryRequest request);

    /**
     * 活动圈量：建秒杀时把限量额度从商品库存划走，只减库存不计销量。
     * 与普通下单争同一 SKU 时，圈走的部分不能再被日常订单买掉，秒杀期内两边互不干扰。
     * 400 表示 SKU 不存在、跨租户、商品不在售或库存不足。
     */
    @PostMapping("/skus/stock-lock")
    Result<Void> lock(@RequestBody StockChangeRequest request);

    /**
     * 释放圈量：活动结束或取消时把未售完的额度还给商品，同样不动销量。
     * 与圈量不成对调用会直接造成库存黑洞，调用失败必须告警人工对账。
     */
    @PostMapping("/skus/stock-unlock")
    Result<Void> unlock(@RequestBody StockChangeRequest request);

    /**
     * 按业务号释放整场活动的圈量：活动结束、取消、创建失败或崩溃清理都走这里。
     * 与 unlock 的分工是幂等——商品侧按 (bizId, skuId) 认账，已释放直接返回，
     * 定时任务、重试与人工补偿重复调用都不会把库存加两次；unlock 按数量回补，只给单个名额。
     * 400 表示 SKU 不存在、跨租户或缺少业务号。
     */
    @PostMapping("/skus/stock-release")
    Result<Void> release(@RequestBody StockChangeRequest request);
}
