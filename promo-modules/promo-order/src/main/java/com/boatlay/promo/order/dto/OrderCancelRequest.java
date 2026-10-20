package com.boatlay.promo.order.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 取消订单请求：取消理由留档，同时回写 order_info.cancel_reason。
 * 理由可为空串或不传，只限长度——商家取消时经常只是清理挂单，没有说明可写。
 */
@Data
public class OrderCancelRequest {

    @Size(max = 255, message = "取消原因最长255个字符")
    private String reason;
}
