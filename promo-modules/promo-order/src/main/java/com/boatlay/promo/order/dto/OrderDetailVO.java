package com.boatlay.promo.order.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单详情：订单全字段 + 明细快照 + 状态轨迹。
 * 收货信息只在详情暴露，列表行不带——列表常被商家侧批量翻看，地址属于敏感字段。
 */
@Data
public class OrderDetailVO {

    private Long id;

    private String orderNo;

    private String tenantId;

    private Long buyerId;

    /** 秒杀活动 ID，普通订单为空；前端据此把这一单链回活动页 */
    private Long activityId;

    /** 状态：0待支付 1已支付 2已发货 3已完成 4已取消 5已退款 */
    private Integer status;

    private BigDecimal goodsAmount;

    private BigDecimal freightAmount;

    private BigDecimal discountAmount;

    private BigDecimal payAmount;

    /** 支付方式：1 支付宝 2 微信，未支付时为空 */
    private Integer payType;

    /** 第三方交易号，未支付时为空 */
    private String outTradeNo;

    private String receiverName;

    private String receiverPhone;

    private String receiverAddress;

    private String remark;

    private String cancelReason;

    private LocalDateTime paidAt;

    private LocalDateTime shippedAt;

    private LocalDateTime finishedAt;

    private LocalDateTime cancelledAt;

    private LocalDateTime createdAt;

    /** 明细快照，按明细 ID 升序 */
    private List<OrderItemVO> items;

    /** 状态轨迹，按发生时间正序 */
    private List<OrderStatusLogVO> statusLogs;
}
