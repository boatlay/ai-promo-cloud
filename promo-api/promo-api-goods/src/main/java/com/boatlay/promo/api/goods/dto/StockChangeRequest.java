package com.boatlay.promo.api.goods.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 库存变更请求：一次订单涉及的 SKU 明细整批提交，商品侧按同一事务处理。
 */
@Data
public class StockChangeRequest {

    /** 租户 ID：SKU 归属校验依据，跨租户明细直接拒绝 */
    @NotBlank(message = "租户ID不能为空")
    @Size(max = 64, message = "租户ID最长64个字符")
    private String tenantId;

    /** SKU 明细，同一 SKU 重复出现由调用方先行合并 */
    @NotEmpty(message = "库存变更明细不能为空")
    @Size(max = 50, message = "单次库存变更不能超过50条")
    private List<@Valid SkuQuantityItem> items;

    /**
     * 圈量业务号：营销侧传活动 ID，商品侧据此建台账做幂等。
     * 只有圈量与释放需要，下单扣减、取消回补与名额回补不传。
     */
    private Long bizId;
}
