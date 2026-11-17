package com.boatlay.promo.api.goods.dto;

import lombok.Data;

/**
 * SKU 归属反查出参：一个 SKU 属于哪个租户、SPU 与 SKU 各自状态。
 * 订单服务下单前用它判定这批 SKU 是不是同一个商家，以及商品是否在售。
 * 只承载判定要用的最小字段，不回价格库存这类快照信息。
 */
@Data
public class SkuTenantVO {

    /** SKU ID */
    private Long skuId;

    /** SKU 归属租户，即商家标识 */
    private String tenantId;

    /** 所属 SPU 状态：0 草稿 1 上架 2 下架 */
    private Integer spuStatus;

    /** SKU 状态：1 正常 0 停用 */
    private Integer skuStatus;
}
