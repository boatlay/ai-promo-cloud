package com.boatlay.promo.ai.service;

import com.boatlay.promo.ai.dto.MarketingCopyVO;
import com.boatlay.promo.ai.support.AiModelCaller;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 营销文案生成：商家给出主题、品类、人群与语气，模型产出多套可用的促销文案。
 *
 * <p>与诊断类接口不同，这里没有下游事实要预取——文案是纯生成，输入本身就是全部约束。
 * 但"不编造"的底线仍要守：提示词禁止模型自行补折扣、库存与活动时间，也禁止绝对化用语。
 * 模型被要求只回 JSON 数组，解析失败按系统错误处理，不把半截文本当文案返回。
 */
@Service
public class MarketingCopyService {

    private static final Logger log = LoggerFactory.getLogger(MarketingCopyService.class);

    private static final int DEFAULT_COUNT = 3;
    private static final int MIN_COUNT = 1;
    private static final int MAX_COUNT = 5;
    private static final int MAX_THEME_LENGTH = 50;
    private static final int MAX_CONDITION_LENGTH = 30;
    private static final String DEFAULT_TONE = "活泼";

    private static final String SYSTEM_PROMPT = """
            你是电商促销文案助手，为商家的秒杀活动写文案。
            只输出一个 JSON 数组，不要输出解释、前后缀或 Markdown 代码块。
            数组元素结构固定为：
            {"title":"标题，20 字以内","slogan":"一句话卖点，30 字以内","body":"正文，60 至 120 字","hashtags":["话题标签"]}
            要求：每套文案切入角度不同；不编造未给出的折扣数字、库存数量与活动时间；
            不使用「最」「第一」「绝对」「国家级」等违反广告法的表述。
            """;

    private final ChatClient chatClient;

    private final ObjectMapper objectMapper;

    private final AiModelCaller modelCaller;

    public MarketingCopyService(ChatClient.Builder chatClientBuilder, ObjectMapper objectMapper,
                                AiModelCaller modelCaller) {
        this.chatClient = chatClientBuilder.build();
        this.objectMapper = objectMapper;
        this.modelCaller = modelCaller;
    }

    /**
     * 生成文案。主题必填；品类、人群、语气可省，省略即不让模型去猜；
     * 套数默认 3，限定 1 到 5，越界直接拒绝而不是静默改数。
     */
    public MarketingCopyVO generate(String theme, String category, String audience, String tone, Integer count) {
        String cleanTheme = requireText(theme, "主题", MAX_THEME_LENGTH);
        String cleanCategory = optionalText(category, "品类", MAX_CONDITION_LENGTH);
        String cleanAudience = optionalText(audience, "人群", MAX_CONDITION_LENGTH);
        String cleanTone = optionalText(tone, "语气", MAX_CONDITION_LENGTH);
        if (cleanTone == null) {
            cleanTone = DEFAULT_TONE;
        }
        int size = normalizeCount(count);

        String raw = callModel(cleanTheme, cleanCategory, cleanAudience, cleanTone, size);
        List<MarketingCopyVO.Copy> copies = parse(raw, size);
        log.info("营销文案生成完成: theme={} count={}", cleanTheme, copies.size());
        return new MarketingCopyVO(cleanTheme, cleanCategory, cleanAudience, cleanTone, copies.size(), copies);
    }

    private String requireText(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new BizException(Code.PARAM_INVALID, field + "不能为空");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new BizException(Code.PARAM_INVALID, field + "过长，最多 " + maxLength + " 字");
        }
        return trimmed;
    }

    private String optionalText(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new BizException(Code.PARAM_INVALID, field + "过长，最多 " + maxLength + " 字");
        }
        return trimmed;
    }

    private int normalizeCount(Integer count) {
        if (count == null) {
            return DEFAULT_COUNT;
        }
        if (count < MIN_COUNT || count > MAX_COUNT) {
            throw new BizException(Code.PARAM_INVALID,
                    "文案套数需在 " + MIN_COUNT + " 到 " + MAX_COUNT + " 之间");
        }
        return count;
    }

    private String callModel(String theme, String category, String audience, String tone, int count) {
        String raw;
        try {
            raw = modelCaller.call("marketing-copy", chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(buildUserPrompt(theme, category, audience, tone, count)));
        } catch (RuntimeException e) {
            log.error("调用大模型生成文案失败: theme={}", theme, e);
            throw new BizException(Code.SYSTEM_ERROR, "文案生成服务暂不可用，请稍后再试");
        }
        if (raw == null || raw.isBlank()) {
            throw new BizException(Code.SYSTEM_ERROR, "文案生成结果为空，请稍后重试");
        }
        return raw;
    }

    /** 把输入条件摊平成清单；没给的项不写进提示词，免得模型把"未指定"当成可自由发挥 */
    private String buildUserPrompt(String theme, String category, String audience, String tone, int count) {
        StringBuilder sb = new StringBuilder();
        sb.append("主题：").append(theme).append('\n');
        if (category != null) {
            sb.append("品类：").append(category).append('\n');
        }
        if (audience != null) {
            sb.append("目标人群：").append(audience).append('\n');
        }
        sb.append("语气：").append(tone).append('\n');
        sb.append("套数：").append(count).append('\n');
        sb.append("请生成 ").append(count).append(" 套文案。");
        return sb.toString();
    }

    private List<MarketingCopyVO.Copy> parse(String raw, int size) {
        String json = extractJsonArray(raw);
        List<MarketingCopyVO.Copy> copies;
        try {
            copies = objectMapper.readValue(json, new TypeReference<List<MarketingCopyVO.Copy>>() {
            });
        } catch (Exception e) {
            log.error("模型返回的文案无法解析为 JSON 数组: raw={}", raw, e);
            throw new BizException(Code.SYSTEM_ERROR, "文案生成结果格式异常，请稍后重试");
        }
        if (copies == null || copies.isEmpty()) {
            throw new BizException(Code.SYSTEM_ERROR, "文案生成结果为空，请稍后重试");
        }
        return copies.stream().limit(size).toList();
    }

    /**
     * 截出 JSON 数组：有的模型会把结果包在 ```json 围栏里，
     * 这里只认第一个 [ 到最后一个 ]，围栏与前后说明一并丢弃。
     */
    private String extractJsonArray(String raw) {
        int start = raw.indexOf('[');
        int end = raw.lastIndexOf(']');
        if (start < 0 || end <= start) {
            log.error("模型返回内容不含 JSON 数组: raw={}", raw);
            throw new BizException(Code.SYSTEM_ERROR, "文案生成结果格式异常，请稍后重试");
        }
        return raw.substring(start, end + 1);
    }
}
