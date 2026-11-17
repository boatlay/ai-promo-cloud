package com.boatlay.promo.marketing.mq;

import com.boatlay.promo.api.order.dto.SeckillOrderResultMessage;
import com.boatlay.promo.api.order.mq.SeckillMq;
import com.boatlay.promo.marketing.enums.SeckillGrabStatus;
import com.boatlay.promo.marketing.service.SeckillGrabService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * 建单结果消费者：订单在 order 服务落成的那一刻，把抢购结果从"排队中"改成"下单成功"。
 *
 * <p>没有这一步，前端轮询会一直停在排队中——用户抢到了却看不见凭证，只能自己翻订单列表。
 * 结果写失败不报错也不重投：缓存只承担读加速，真实凭证始终是那条订单，
 * 具体取舍在 {@link SeckillGrabService#writeResult} 里，两边共用一套。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(
        topic = SeckillMq.TOPIC_ORDER_RESULT,
        consumerGroup = SeckillMq.GROUP_MARKETING_RESULT,
        maxReconsumeTimes = SeckillMq.MAX_RECONSUME_TIMES)
public class SeckillOrderResultConsumer implements RocketMQListener<SeckillOrderResultMessage> {

    private static final String SUCCESS_TIP = "抢购成功，请在 30 分钟内完成支付";

    private final SeckillGrabService grabService;

    @Override
    public void onMessage(SeckillOrderResultMessage message) {
        if (message.getActivityId() == null || message.getUserId() == null) {
            log.error("建单结果消息缺少活动或用户标识，无法定位结果缓存，丢弃: orderId={}", message.getOrderId());
            return;
        }
        grabService.writeResult(message.getActivityId(), message.getUserId(),
                SeckillGrabStatus.SUCCESS, SUCCESS_TIP, message.getOrderId());
        log.info("抢购结果已回写为下单成功: activityId={} userId={} orderId={}",
                message.getActivityId(), message.getUserId(), message.getOrderId());
    }
}
