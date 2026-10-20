package com.boatlay.promo.order.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 创建订单请求：明细 + 收货信息 + 备注。
 * 单次上限 50 条明细，与商品服务库存变更接口的批量上限对齐。
 */
@Data
public class OrderCreateRequest {

    @NotEmpty(message = "订单明细不能为空")
    @Size(max = 50, message = "单次下单不能超过50条")
    private List<@Valid OrderItemRequest> items;

    @NotNull(message = "收货信息不能为空")
    @Valid
    private ReceiverRequest receiver;

    @Size(max = 255, message = "备注最长255个字符")
    private String remark;
}
