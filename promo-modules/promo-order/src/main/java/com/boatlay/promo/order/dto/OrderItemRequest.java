package com.boatlay.promo.order.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 下单明细项：只带 SKU 与数量，价格与规格一律以商品服务返回的快照为准，
 * 请求里出现的金额字段都不采信，避免调用方自报低价。
 */
@Data
public class OrderItemRequest {

    /** SKU ID */
    @NotNull(message = "SKU ID不能为空")
    private Long skuId;

    /** 购买数量 */
    @NotNull(message = "数量不能为空")
    @Min(value = 1, message = "数量必须大于0")
    @Max(value = 999, message = "单个SKU最多999件")
    private Integer quantity;
}
