package com.boatlay.promo.ai.dto;

import java.math.BigDecimal;

/**
 * 订单答疑出参：订单真实状态 + 模型对该状态的说明。
 * 事实字段由订单服务给出，answer 只负责解释，不参与改写状态。
 */
public record OrderExplainVO(
        String orderNo,
        String statusText,
        BigDecimal payAmount,
        Long activityId,
        String answer) {
}
