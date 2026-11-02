package com.boatlay.promo.ai.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 草稿提交请求：商家在草稿上确认后，把这几个字段原样回传，由 AI 服务转交营销创建。
 *
 * <p>只收创建活动真正需要的参数。商品标题、原价、SPU 不在这里——
 * 它们由营销服务建活动时重新查商品快照，前端传什么都不作数。
 */
public record ActivityDraftApplyRequest(
        Long skuId,
        String activityName,
        BigDecimal seckillPrice,
        Integer totalStock,
        LocalDateTime startAt,
        LocalDateTime endAt) {
}
