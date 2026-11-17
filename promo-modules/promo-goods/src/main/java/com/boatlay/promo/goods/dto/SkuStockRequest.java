package com.boatlay.promo.goods.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * SKU 库存调整请求：覆盖式设置目标库存值。
 */
@Data
public class SkuStockRequest {

    @NotNull(message = "库存不能为空")
    @Min(value = 0, message = "库存不能为负")
    private Integer stock;
}
