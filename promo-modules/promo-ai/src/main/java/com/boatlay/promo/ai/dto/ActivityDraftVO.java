package com.boatlay.promo.ai.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 活动草稿出参：可直接展示给商家确认，确认后原样提交营销的创建接口。
 *
 * <p>商品快照字段由商品服务给出，活动参数由模型从描述中抽取并经服务端二次校验，
 * 两类字段分开带出——商家一眼能看出哪些是事实、哪些是要确认的拟稿值。
 * 草稿不圈库存也不落库，真正创建仍走营销接口并校验商家权限。
 */
public record ActivityDraftVO(
        Long skuId,
        Long spuId,
        String skuCode,
        String productTitle,
        String skuImage,
        Map<String, String> specs,
        BigDecimal originalPrice,
        String activityName,
        BigDecimal seckillPrice,
        BigDecimal discountAmount,
        Integer totalStock,
        Integer perUserLimit,
        LocalDateTime startAt,
        LocalDateTime endAt,
        String summary,
        List<String> warnings) {
}
