package com.boatlay.promo.order.mq;

import com.boatlay.promo.api.order.dto.SeckillOrderTimeoutMessage;
import com.boatlay.promo.api.order.mq.SeckillMq;
import com.boatlay.promo.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * 超时关单消费者：建单时挂下的 30 分钟延迟消息在这里落地。
 *
 * <p>到点先看订单状态：已支付、已取消都属正常结果，跳过不算失败，因此这条消息重投几次
 * 都不会多还名额——状态推进用的是 `status = 0` 条件更新，只有真正把状态推走的那一次才归还名额，
 * 后到的每一轮都拿 0 影响行数，一眼就知道该收手。
 *
 * <p>数据库异常照样往外抛：跳过一轮就再没人替这单收尾，名额会被一直占着。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(
        topic = SeckillMq.TOPIC_ORDER_TIMEOUT,
        consumerGroup = SeckillMq.GROUP_ORDER_TIMEOUT,
        maxReconsumeTimes = SeckillMq.MAX_RECONSUME_TIMES)
public class SeckillOrderTimeoutConsumer implements RocketMQListener<SeckillOrderTimeoutMessage> {

    private final OrderService orderService;

    @Override
    public void onMessage(SeckillOrderTimeoutMessage message) {
        if (message.getOrderId() == null) {
            log.error("超时检查消息缺少订单号，无法定位订单，丢弃");
            return;
        }
        orderService.cancelByTimeout(message.getOrderId());
    }
}
