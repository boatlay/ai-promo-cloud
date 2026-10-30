package com.boatlay.promo.ai.dto;

import com.boatlay.promo.api.marketing.dto.SeckillActivitySummaryVO;

import java.util.List;

/**
 * 可抢活动问答出参：真实活动清单 + 模型基于清单给的一句提醒。
 * activities 为营销侧原样返回的概况，count 与列表长度一致，便于前端直接渲染数量徽标。
 */
public record GrabbableActivitiesVO(
        int count,
        List<SeckillActivitySummaryVO> activities,
        String advice) {
}
