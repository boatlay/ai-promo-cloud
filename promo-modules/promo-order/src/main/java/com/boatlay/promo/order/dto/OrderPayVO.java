package com.boatlay.promo.order.dto;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 收银台报文：前端拿去唤起支付所需的全部字段，同时也是回调要回传的字段。
 * 两者取自同一份数据、由同一次签名串起来，因此照本对象原样提交回调就能通过验签，
 * 中途被改过任何一个字段都会签不上。
 */
@Data
public class OrderPayVO {

    private Long orderId;

    private String orderNo;

    /** 沙箱交易号：收银台每次发起都新签一个，回调按它去重 */
    private String outTradeNo;

    /** 支付方式：1 支付宝 2 微信 */
    private Integer payType;

    /** 应付金额，取订单 pay_amount，不接受前端传值 */
    private BigDecimal amount;

    /** 待签名字段的服务端签名，回调时需原样带回 */
    private String sign;
}
