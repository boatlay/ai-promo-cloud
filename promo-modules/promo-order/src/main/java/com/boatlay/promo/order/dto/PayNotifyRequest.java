package com.boatlay.promo.order.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 支付回调报文：支付平台异步通知的字段，sign 为签名串、不参与签名本身。
 * 报文不带任何身份信息，真实性全靠验签；amount 必须与订单应付金额逐分对齐，
 * 否则一张被改过金额的报文就能把高价单按低价结掉。
 */
@Data
public class PayNotifyRequest {

    @NotBlank(message = "订单号不能为空")
    @Size(max = 64, message = "订单号最长64个字符")
    private String orderNo;

    /** 第三方交易号，order_info.out_trade_no 的唯一键去重就靠它 */
    @NotBlank(message = "交易号不能为空")
    @Size(max = 64, message = "交易号最长64个字符")
    private String outTradeNo;

    /** 支付方式：1 支付宝 2 微信 */
    @NotNull(message = "支付方式不能为空")
    @Min(value = 1, message = "支付方式非法")
    @Max(value = 2, message = "支付方式非法")
    private Integer payType;

    @NotNull(message = "支付金额不能为空")
    @Min(value = 0, message = "支付金额不能为负")
    private BigDecimal amount;

    @NotBlank(message = "签名不能为空")
    @Size(max = 128, message = "签名长度非法")
    private String sign;
}
