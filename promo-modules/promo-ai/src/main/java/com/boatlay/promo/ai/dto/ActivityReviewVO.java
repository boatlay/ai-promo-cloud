package com.boatlay.promo.ai.dto;

import java.math.BigDecimal;

/**
 * 活动复盘出参：营销侧的活动事实 + 订单侧的成交统计 + 模型写的复盘文字。
 *
 * <p>支付成功率由服务端算好带出：它是复盘的核心指标，让模型做除法迟早算错一位；
 * 前端也能直接拿它画进度条，不必再从两段文字里反解析。
 */
public record ActivityReviewVO(
        Long activityId,
        String activityName,
        String statusText,
        BigDecimal seckillPrice,
        BigDecimal originalPrice,
        Integer totalStock,
        Integer availableStock,
        Integer orderCount,
        Integer unpaidCount,
        Integer paidCount,
        Integer cancelledCount,
        Integer refundedCount,
        Integer buyerCount,
        BigDecimal gmv,
        BigDecimal avgPayAmount,
        BigDecimal paidRate,
        String review) {
}
