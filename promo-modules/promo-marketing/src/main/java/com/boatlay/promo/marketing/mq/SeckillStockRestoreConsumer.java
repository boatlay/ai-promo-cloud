package com.boatlay.promo.marketing.mq;

import com.boatlay.promo.api.order.dto.SeckillStockRestoreMessage;
import com.boatlay.promo.api.order.mq.SeckillMq;
import com.boatlay.promo.marketing.service.SeckillActivityService;
import com.boatlay.promo.marketing.service.SeckillGrabService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * 名额回补消费者：秒杀单被取消（用户主动或超时未付）后，把这一份名额还给活动。
 *
 * <p>还回活动的前提是这场还开着。额度键已不在（活动已结束、键已过期）就退一步把库存还给商品——
 * 那份量当初是从货架上划走的，活动散了再没有下一场来接，不还回去就是永久少卖一件。
 *
 * <p>Redis 异常原样抛出交给重投。这里认一个窗口：脚本执行成功而 ACK 丢失时消息会重投，
 * 于是多还一份、方向上是超卖一件。要彻底堵住得引入去重表，而扣减一侧已经靠预生成主键
 * 把重复挡在数据库外，两侧对不齐的少量差额由活动结束时的取删与对账收口。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(
        topic = SeckillMq.TOPIC_STOCK_RESTORE,
        consumerGroup = SeckillMq.GROUP_MARKETING_RESTORE,
        maxReconsumeTimes = SeckillMq.MAX_RECONSUME_TIMES)
public class SeckillStockRestoreConsumer implements RocketMQListener<SeckillStockRestoreMessage> {

    private final SeckillGrabService grabService;

    private final SeckillActivityService activityService;

    @Override
    public void onMessage(SeckillStockRestoreMessage message) {
        if (message.getActivityId() == null || message.getUserId() == null
                || message.getQuantity() == null || message.getQuantity() <= 0) {
            log.error("名额回补消息缺少活动、用户或数量，无法定位额度键与名单，丢弃: orderId={}", message.getOrderId());
            return;
        }

        if (grabService.refundQuota(message.getActivityId(), message.getUserId(), message.getQuantity())) {
            return;
        }

        if (message.getSkuId() == null || message.getTenantId() == null) {
            log.error("活动额度键已失效，消息又缺少 SKU 与租户，无从回退给商品，需人工对账: orderId={} activityId={}",
                    message.getOrderId(), message.getActivityId());
            return;
        }
        activityService.unlockQuietly(message.getTenantId(), message.getSkuId(), message.getQuantity());
        log.info("活动额度键已失效，名额回退给商品: orderId={} activityId={} skuId={} quantity={}",
                message.getOrderId(), message.getActivityId(), message.getSkuId(), message.getQuantity());
    }
}
