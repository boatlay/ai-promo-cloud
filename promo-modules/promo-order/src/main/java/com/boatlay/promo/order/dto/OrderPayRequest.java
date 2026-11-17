package com.boatlay.promo.order.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 发起支付请求：收银台只要知道买家选哪种支付方式。
 * 金额不在入参里，一律取订单自己的 pay_amount——若由前端传金额，
 * 一张改成 0.01 的报文就能把高价单结掉，这个口子不能开。
 */
@Data
public class OrderPayRequest {

    /** 支付方式：1 支付宝 2 微信 */
    @NotNull(message = "支付方式不能为空")
    @Min(value = 1, message = "支付方式非法")
    @Max(value = 2, message = "支付方式非法")
    private Integer payType;
}
