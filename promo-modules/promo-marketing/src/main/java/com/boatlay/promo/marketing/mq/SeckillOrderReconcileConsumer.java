package com.boatlay.promo.marketing.mq;

import com.boatlay.promo.api.order.OrderClient;
import com.boatlay.promo.api.order.dto.OrderBriefVO;
import com.boatlay.promo.api.order.dto.SeckillOrderReconcileMessage;
import com.boatlay.promo.api.order.mq.SeckillMq;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.marketing.enums.SeckillGrabStatus;
import com.boatlay.promo.marketing.service.SeckillActivityService;
import com.boatlay.promo.marketing.service.SeckillGrabService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.stereotype.Component;

/**
 * 下单对账消费者：投递结果不明的抢购，延迟 2 分钟后拿预生成的 orderId 去订单服务问一句。
 *
 * <p>在，说明下单消息其实投递成功了，只是应答没回来——名额保留，结果补成成功；
 * 不在，才是真失败，回补名额、摘掉名单，用户可以重抢。这一步是压测暴露的超发问题的收口：
 * 此前回调一报异常就当场回补，但消息多数已经进了 broker，订单照建，一份额度卖了两单。
 *
 * <p>订单服务不可达或答了无法归类的错误时，抛出去交给重投，三次不成进死信等人工——
 * 对账的目的是给出确定答案，"查不了"不能当成"不存在"处理，那等于换了个地方继续超发。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@RocketMQMessageListener(
        topic = SeckillMq.TOPIC_ORDER_RECONCILE,
        consumerGroup = SeckillMq.GROUP_MARKETING_RECONCILE,
        maxReconsumeTimes = SeckillMq.MAX_RECONSUME_TIMES)
public class SeckillOrderReconcileConsumer implements RocketMQListener<SeckillOrderReconcileMessage> {

    private static final String SUCCESS_TIP = "抢购成功，请在 30 分钟内完成支付";

    private static final String FAILED_TIP = "活动太火爆，请重新抢购";

    private final SeckillGrabService grabService;

    private final SeckillActivityService activityService;

    private final OrderClient orderClient;

    @Override
    public void onMessage(SeckillOrderReconcileMessage message) {
        if (message.getActivityId() == null || message.getUserId() == null || message.getOrderId() == null) {
            log.error("对账消息缺少活动、用户或订单标识，无法核对，丢弃: orderId={}", message.getOrderId());
            return;
        }

        if (orderExists(message)) {
            grabService.writeResult(message.getActivityId(), message.getUserId(),
                    SeckillGrabStatus.SUCCESS, SUCCESS_TIP, message.getOrderId());
            log.info("对账确认订单已落成，名额保留: activityId={} userId={} orderId={}",
                    message.getActivityId(), message.getUserId(), message.getOrderId());
            return;
        }
        refundAndFail(message);
    }

    /**
     * 订单是否落成。只认两个确定答案：成功码代表在，参数错误码代表不在。
     * 其余业务码与调用异常都说明订单服务现在答不了，抛出重投而非猜一个方向。
     */
    private boolean orderExists(SeckillOrderReconcileMessage message) {
        Result<OrderBriefVO> result;
        try {
            result = orderClient.briefByOrderId(message.getOrderId(), message.getUserId());
        } catch (RuntimeException e) {
            log.warn("对账查询订单失败，等待重投: orderId={}", message.getOrderId(), e);
            throw e;
        }
        if (result == null) {
            throw new IllegalStateException("对账查询订单无应答: orderId=" + message.getOrderId());
        }
        if (result.getCode() == Code.SUCCESS.getCode() && result.getData() != null) {
            return true;
        }
        if (result.getCode() == Code.PARAM_INVALID.getCode()) {
            return false;
        }
        throw new IllegalStateException("对账查询订单结果无法判定: orderId=" + message.getOrderId()
                + " code=" + result.getCode() + " message=" + result.getMessage());
    }

    /**
     * 订单确实没落成：回补名额并把结果改成失败。
     *
     * <p>额度键已随活动结束消失时，退一步把库存还给商品——与名额回补消费者同一套收口，
     * 那份量当初是从货架上划走的，不还回去就永久少卖一件。归还脚本按名单幂等，
     * 同一条对账被重复消费时第二次直接报"已归还"，不会把一份额度加回两遍。
     */
    private void refundAndFail(SeckillOrderReconcileMessage message) {
        int quantity = message.getQuantity() == null || message.getQuantity() <= 0 ? 1 : message.getQuantity();
        if (!grabService.refundQuota(message.getActivityId(), message.getUserId(), quantity)) {
            if (message.getSkuId() == null || message.getTenantId() == null) {
                log.error("活动额度键已失效，消息又缺少 SKU 与租户，无从回退给商品，需人工对账: orderId={} activityId={}",
                        message.getOrderId(), message.getActivityId());
                return;
            }
            activityService.unlockQuietly(message.getTenantId(), message.getSkuId(), quantity);
        }
        grabService.writeResult(message.getActivityId(), message.getUserId(),
                SeckillGrabStatus.FAILED, FAILED_TIP, null);
        log.info("对账确认订单未落成，名额已归还: activityId={} userId={} orderId={}",
                message.getActivityId(), message.getUserId(), message.getOrderId());
    }
}
