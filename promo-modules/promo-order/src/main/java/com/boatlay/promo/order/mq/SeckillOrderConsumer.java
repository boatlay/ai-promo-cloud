package com.boatlay.promo.order.mq;

import com.boatlay.promo.api.order.dto.SeckillOrderMessage;
import com.boatlay.promo.api.order.mq.SeckillMq;
import com.boatlay.promo.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * 秒杀下单消费者：营销侧预扣成功后投递的消息，在这里落成正式订单。
 *
 * <p>建单过程中的异常一律往外抛，交给 broker 重投。这里吞异常等于消息丢失——
 * 用户名额已在 Redis 扣掉、订单却没建出来，活动额度就这么凭空蒸发一份，
 * 比多消费几遍严重得多。重复投递不会多下单，因为订单主键由营销侧预生成，
 * 第二次插入必然撞主键，由 {@link OrderService#createSeckillOrder} 判为重复后正常 ACK。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(
        topic = SeckillMq.TOPIC_ORDER_CREATE,
        consumerGroup = SeckillMq.GROUP_ORDER_SECKILL,
        // 重投三次还不成功就是消费不了，继续投只会占着消费线程，之后进死信队列由人工看
        maxReconsumeTimes = SeckillMq.MAX_RECONSUME_TIMES)
public class SeckillOrderConsumer implements RocketMQListener<SeckillOrderMessage> {

    private final OrderService orderService;

    @Override
    public void onMessage(SeckillOrderMessage message) {
        if (missingRequired(message)) {
            // 契约字段残缺的消息重投多少次都不会变好，留痕后直接丢弃，别拖慢正常消息的消费
            log.error("秒杀下单消息缺少必要字段，丢弃不重投: activityId={} skuId={} quantity={}",
                    message.getActivityId(), message.getSkuId(), message.getQuantity());
            return;
        }
        orderService.createSeckillOrder(message);
    }

    private boolean missingRequired(SeckillOrderMessage message) {
        return message.getOrderId() == null
                || message.getTenantId() == null
                || message.getUserId() == null
                || message.getQuantity() == null || message.getQuantity() <= 0
                || message.getOriginalPrice() == null
                || message.getSeckillPrice() == null;
    }
}
