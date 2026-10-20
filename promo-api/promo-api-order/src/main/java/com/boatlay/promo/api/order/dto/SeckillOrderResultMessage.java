package com.boatlay.promo.api.order.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 建单结果通知（topic：seckill-order-result）。
 *
 * <p>订单在 order 服务落成后，营销侧的抢购结果缓存还停在"排队中"，前端轮询看到的
 * 一直是未完成 —— 这条消息负责把真实结果回填进 Redis。之所以用消息而不是让
 * order 反向调用 marketing 的接口：建单事务刚提交，再挂一次同步 RPC 等于把
 * 刚削掉的峰值压力从另一条路送回服务间调用链上。
 *
 * @author boatlay
 * @since 2026-10
 */
@Data
public class SeckillOrderResultMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 订单 ID，与下单消息里预生成的同一个号 */
    private Long orderId;

    /** 活动 ID，结果缓存键的一半 */
    private Long activityId;

    /** 抢购人，结果缓存键的另一半 */
    private Long userId;
}
