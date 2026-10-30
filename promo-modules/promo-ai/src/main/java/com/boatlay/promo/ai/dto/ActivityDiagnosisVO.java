package com.boatlay.promo.ai.dto;

import java.math.BigDecimal;

/**
 * 活动诊断出参：营销侧的真实数据 + 大模型基于数据写的诊断结论。
 *
 * <p>把事实字段（状态、余量、价格）与 AI 生成的 diagnosis 分开带出，
 * 前端既能直接展示确定性的指标，也能单独渲染那段自然语言，不必从一段文本里反解析数字。
 */
public record ActivityDiagnosisVO(
        Long activityId,
        String activityName,
        String statusText,
        Integer totalStock,
        Integer availableStock,
        Boolean grabbable,
        BigDecimal seckillPrice,
        BigDecimal originalPrice,
        String diagnosis) {
}
