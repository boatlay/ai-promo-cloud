package com.boatlay.promo.ai.dto;

import java.util.List;

/**
 * 营销文案出参：回显输入条件 + 模型生成的多套文案。
 *
 * <p>文案拆成 title / slogan / body / hashtags 四个字段而不是一段长文本，
 * 前端可以按卡片排版，也省去从整段文字里反解析结构；count 与 copies 长度一致，便于直接渲染数量。
 */
public record MarketingCopyVO(
        String theme,
        String category,
        String audience,
        String tone,
        int count,
        List<Copy> copies) {

    /** 一套文案：标题、一句话卖点、正文、话题标签 */
    public record Copy(String title, String slogan, String body, List<String> hashtags) {
    }
}
