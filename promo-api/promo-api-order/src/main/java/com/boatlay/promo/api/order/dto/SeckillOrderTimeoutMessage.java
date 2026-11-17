package com.boatlay.promo.api.order.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 订单超时取消消息（topic：seckill-order-timeout，30 分钟延迟投递）。
 *
 * <p>订单建成功后由 order 服务自发，到期由自己消费：只做"仍未支付就取消"这一件事。
 * 因此消息体只带订单号，活动 ID、商品数量这些取消时要用的数据回到订单里现读，
 * 不必在消息里预存一份 —— 预存的快照和订单本身就可能不一致。
 *
 * @author boatlay
 * @since 2026-10
 */
@Data
public class SeckillOrderTimeoutMessage implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 待检查的订单 ID */
    private Long orderId;
}
