package com.boatlay.promo.api.order.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单简报：只带问答需要的字段，不暴露收货地址等敏感信息。
 * statusText 由订单服务按状态码翻译好带出，消费方不必各自维护一份状态文案。
 */
@Data
public class OrderBriefVO {

    private String orderNo;

    /** 秒杀活动 ID，普通订单为空；据此判断这一单是否走的秒杀链路 */
    private Long activityId;

    /** 状态：0 待支付 1 已支付 2 已发货 3 已完成 4 已取消 5 已退款 */
    private Integer status;

    /** 状态文案，由订单服务翻译 */
    private String statusText;

    private BigDecimal payAmount;

    private String receiverName;

    private LocalDateTime createdAt;

    private LocalDateTime paidAt;

    private LocalDateTime shippedAt;

    private LocalDateTime finishedAt;

    private LocalDateTime cancelledAt;

    private String cancelReason;
}
