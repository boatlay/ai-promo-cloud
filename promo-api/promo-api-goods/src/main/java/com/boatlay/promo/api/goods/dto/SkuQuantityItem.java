package com.boatlay.promo.api.goods.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * SKU 数量项：库存变更的最小单元，扣减与回补共用同一结构。
 */
@Data
public class SkuQuantityItem {

    /** SKU ID */
    @NotNull(message = "SKU ID不能为空")
    private Long skuId;

    /** 数量，正数 */
    @NotNull(message = "数量不能为空")
    @Min(value = 1, message = "数量必须大于0")
    private Integer quantity;
}
