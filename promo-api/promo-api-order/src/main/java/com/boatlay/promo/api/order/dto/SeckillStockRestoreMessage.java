package com.boatlay.promo.api.order.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 活动名额回补消息（topic：seckill-stock-restore）。
 *
 * <p>订单取消（用户主动或超时未付）后由 order 发出，营销侧收到后把额度加回 Redis、
 * 并将用户移出已抢名单，用户可以重新抢这一场。之所以带上 SKU 与租户：
 * 活动这时可能已经结束、额度键已被摘掉，名额再还给一个不存在的活动没有意义，
 * 消费方要能退一步把这份库存直接还给商品。
 *
 * @author boatlay
 * @since 2026-10
 */
@Data
public class SeckillStockRestoreMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 订单 ID，仅用于排查时串起链路 */
    private Long orderId;

    /** 活动 ID */
    private Long activityId;

    /** 需要归还名额的租户，退化为还商品库存时按它定位 SKU 归属 */
    private String tenantId;

    /** 抢购人，已抢名单里的成员标识 */
    private Long userId;

    /** 名额所属 SKU，活动已结束时的回退路径要用 */
    private Long skuId;

    /** 归还数量，按订单项快照回算 */
    private Integer quantity;
}
