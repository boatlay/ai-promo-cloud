package com.boatlay.promo.api.order.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 秒杀下单对账消息（topic：seckill-order-reconcile）。
 *
 * <p>投递结果"不明"时由 marketing 自投自消：异步发送的回调报异常或应答非 SEND_OK，
 * 并不等于消息没进 broker——超时、流控这类失败发生时，消息往往已经落盘，只是应答没回来。
 * 这时如果当场回补名额，订单稍后照样会被消费出来，等于一份额度卖了两单。
 *
 * <p>所以先把判定推迟：延迟一段时间后，拿预生成的 orderId 去订单服务问一句"这单在不在"。
 * 在，说明消息投递其实成功了，名额保留；不在，才是真失败，名额归还、名单摘人。
 * 消息里带 SKU 与租户，是为了额度键随活动结束消失时，还能退一步把库存还给商品。
 *
 * @author boatlay
 * @since 2026-12
 */
@Data
public class SeckillOrderReconcileMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 抢购时预生成的订单 ID，对账的存在性判定就靠它 */
    private Long orderId;

    /** 活动 ID */
    private Long activityId;

    /** 活动所属租户，退化为还商品库存时按它定位 SKU 归属 */
    private String tenantId;

    /** 抢购人，真失败时要把他从已抢名单里摘掉 */
    private Long userId;

    /** 名额所属 SKU，活动已结束时的回退路径要用 */
    private Long skuId;

    /** 预扣数量，回补时原样归还 */
    private Integer quantity;
}
