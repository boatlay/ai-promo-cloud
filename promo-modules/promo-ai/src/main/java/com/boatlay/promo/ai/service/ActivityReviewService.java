package com.boatlay.promo.ai.service;

import com.boatlay.promo.ai.dto.ActivityReviewVO;
import com.boatlay.promo.ai.support.AiModelCaller;
import com.boatlay.promo.api.marketing.SeckillActivityClient;
import com.boatlay.promo.api.marketing.dto.SeckillActivitySummaryVO;
import com.boatlay.promo.api.order.OrderClient;
import com.boatlay.promo.api.order.dto.ActivityOrderStatsVO;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 活动复盘：营销侧的活动事实 + 订单侧的成交统计，交给大模型写「结论 / 问题 / 下一步」。
 *
 * <p>与活动诊断的分工：诊断看的是"此刻还能不能卖"，数据只来自营销；复盘看的是"卖得怎么样"，
 * 必须叠加订单侧的成交与弃单分布，否则只有余量没有成交额，说不清这场活动到底成不成功。
 *
 * <p>两路数据都取到才调模型：缺任何一路都直接报错，不让模型在少一半事实时硬写复盘。
 * 派生指标（支付成功率）在服务端算好再交给模型，提示词禁止它自己再做除法。
 */
@Service
public class ActivityReviewService {

    private static final Logger log = LoggerFactory.getLogger(ActivityReviewService.class);

    private static final String SYSTEM_PROMPT = """
            你是资深营销运营分析师，面向商家复盘一场秒杀活动。
            只依据给出的事实数据作答，不得编造未提供的数字、用户反馈或活动；数据不足以判断时直说不确定。
            输出分三段：复盘结论、问题、下一步，每段两到三句话，不要客套话，不要重复罗列原始字段。
            判断成交好坏请用给出的支付成功率、成交额与客单价，不要自行做除法或换算。
            """;

    private final SeckillActivityClient activityClient;

    private final OrderClient orderClient;

    private final ChatClient chatClient;

    private final AiModelCaller modelCaller;

    public ActivityReviewService(SeckillActivityClient activityClient, OrderClient orderClient,
                                 ChatClient.Builder chatClientBuilder, AiModelCaller modelCaller) {
        this.activityClient = activityClient;
        this.orderClient = orderClient;
        this.chatClient = chatClientBuilder.build();
        this.modelCaller = modelCaller;
    }

    /**
     * 复盘一场秒杀活动：定位活动 → 取订单统计 → 交给模型写复盘。
     * 租户随请求同时下传两个下游，别家活动在营销侧就按不存在返回，订单也只统计本租户。
     */
    public ActivityReviewVO review(Long activityId, String tenantId) {
        SeckillActivitySummaryVO activity = requireActivity(activityId, tenantId);
        ActivityOrderStatsVO stats = requireStats(activityId, tenantId);
        BigDecimal paidRate = paidRate(stats);
        String review = modelCaller.call("activity-review", chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(buildUserPrompt(activity, stats, paidRate)));
        log.info("活动复盘完成: activityId={} tenantId={} orderCount={} paidCount={} gmv={}",
                activityId, tenantId, stats.getOrderCount(), stats.getPaidCount(), stats.getGmv());
        return new ActivityReviewVO(
                activity.getActivityId(),
                activity.getActivityName(),
                activity.getStatusText(),
                activity.getSeckillPrice(),
                activity.getOriginalPrice(),
                activity.getTotalStock(),
                activity.getAvailableStock(),
                stats.getOrderCount(),
                stats.getUnpaidCount(),
                stats.getPaidCount(),
                stats.getCancelledCount(),
                stats.getRefundedCount(),
                stats.getBuyerCount(),
                stats.getGmv(),
                stats.getAvgPayAmount(),
                paidRate,
                review);
    }

    private SeckillActivitySummaryVO requireActivity(Long activityId, String tenantId) {
        Result<SeckillActivitySummaryVO> result;
        try {
            result = activityClient.summary(activityId, tenantId);
        } catch (RuntimeException e) {
            log.warn("查询活动实时数据失败: activityId={} tenantId={}", activityId, tenantId, e);
            throw new BizException(Code.SYSTEM_ERROR, "营销服务暂不可用，请稍后再试");
        }
        if (result == null || result.getCode() != Code.SUCCESS.getCode() || result.getData() == null) {
            throw new BizException(Code.PARAM_INVALID,
                    result == null ? "营销服务无应答" : result.getMessage());
        }
        return result.getData();
    }

    /**
     * 订单统计取不到就当复盘不成立：成交额与成交率全来自这里，缺了只剩一份活动配置，
     * 写出来的复盘等于凭余量猜战绩。
     */
    private ActivityOrderStatsVO requireStats(Long activityId, String tenantId) {
        Result<ActivityOrderStatsVO> result;
        try {
            result = orderClient.activityStats(activityId, tenantId);
        } catch (RuntimeException e) {
            log.warn("查询活动订单统计失败: activityId={} tenantId={}", activityId, tenantId, e);
            throw new BizException(Code.SYSTEM_ERROR, "订单服务暂不可用，请稍后再试");
        }
        if (result == null || result.getCode() != Code.SUCCESS.getCode() || result.getData() == null) {
            throw new BizException(Code.PARAM_INVALID,
                    result == null ? "订单服务无应答" : result.getMessage());
        }
        return result.getData();
    }

    /** 支付成功率（%）：支付成功单数 / 下单总数，保留一位小数；没有下单时无从计算，返回空 */
    private BigDecimal paidRate(ActivityOrderStatsVO stats) {
        if (stats.getOrderCount() == null || stats.getOrderCount() == 0 || stats.getPaidCount() == null) {
            return null;
        }
        return BigDecimal.valueOf(stats.getPaidCount())
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(stats.getOrderCount()), 1, RoundingMode.HALF_UP);
    }

    /** 把两路数据摊平成"事实清单"，字段名写清楚，减少模型误解编码含义的空间 */
    private String buildUserPrompt(SeckillActivitySummaryVO a, ActivityOrderStatsVO s, BigDecimal paidRate) {
        return "活动ID：" + a.getActivityId() + "\n"
                + "活动名称：" + a.getActivityName() + "\n"
                + "状态：" + a.getStatusText() + "\n"
                + "时间窗口：" + a.getStartAt() + " 至 " + a.getEndAt() + "\n"
                + "额度：共 " + a.getTotalStock() + " 件，当前剩余 " + a.getAvailableStock() + " 件\n"
                + "价格：秒杀价 " + a.getSeckillPrice() + "，原价 " + a.getOriginalPrice() + "\n"
                + "下单：" + s.getOrderCount() + " 笔（待支付 " + s.getUnpaidCount()
                + "，支付成功 " + s.getPaidCount()
                + "，已取消 " + s.getCancelledCount()
                + "，已退款 " + s.getRefundedCount() + "）\n"
                + "成交额：" + s.getGmv() + " 元，客单价："
                + (s.getAvgPayAmount() == null ? "无成交" : s.getAvgPayAmount() + " 元") + "\n"
                + "支付成功率：" + (paidRate == null ? "无下单，无法计算" : paidRate + "%")
                + "，去重买家：" + s.getBuyerCount() + " 人\n"
                + "首笔支付：" + s.getFirstPaidAt() + "，末笔支付：" + s.getLastPaidAt() + "\n"
                + "说明：活动结束（含到期自动结束）后，没卖完的额度已还回商品库存，"
                + "余量读作 0 属正常，不能据此判断售罄；成交以订单统计为准。\n"
                + "请据此给出复盘。";
    }
}
