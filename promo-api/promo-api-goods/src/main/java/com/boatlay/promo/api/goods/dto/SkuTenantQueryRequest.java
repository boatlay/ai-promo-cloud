package com.boatlay.promo.api.goods.dto;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 * SKU 归属反查请求：一批 skuId。下单校验过明细非空，这里再兜一层防御性约束。
 */
@Data
public class SkuTenantQueryRequest {

    /** 待反查归属的 SKU ID 集合 */
    @NotEmpty(message = "SKU ID列表不能为空")
    private List<Long> skuIds;
}
