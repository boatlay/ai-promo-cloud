package com.boatlay.promo.ai.service;

import com.boatlay.promo.ai.dto.ActivityDraftRequest;
import com.boatlay.promo.ai.dto.ActivityDraftVO;
import com.boatlay.promo.ai.support.AiModelCaller;
import com.boatlay.promo.api.goods.GoodsStockClient;
import com.boatlay.promo.api.goods.dto.SkuSnapshotVO;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.Result;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * 秒杀活动草稿：把商家的一句话描述抽成可直接提交的活动参数。
 *
 * <p>只生成草稿，不圈库存也不落库。商品标题、原价、规格来自商品服务快照，
 * 模型只负责把"下周三晚八点、限量一百件、九块九"翻译成字段；
 * 抽出来的值还要过一遍与营销创建接口同口径的硬校验，避免草稿看着像样、提交时才被打回。
 * 真正创建仍由商家走 {@code POST /marketing/seckill/activities}，权限也在营销侧校验。
 */
@Service
public class ActivityDraftService {

    private static final Logger log = LoggerFactory.getLogger(ActivityDraftService.class);

    private static final int MAX_REQUIREMENT_LENGTH = 500;
    private static final int MAX_NAME_LENGTH = 128;
    private static final int MAX_TOTAL_STOCK = 100000;
    private static final int LARGE_STOCK_THRESHOLD = 10000;
    private static final int FIXED_PER_USER_LIMIT = 1;
    private static final BigDecimal MIN_DISCOUNT_RATE = new BigDecimal("0.10");

    private final GoodsStockClient goodsStockClient;

    private final ChatClient chatClient;

    private final ObjectMapper objectMapper;

    private final AiModelCaller modelCaller;

    public ActivityDraftService(GoodsStockClient goodsStockClient, ChatClient.Builder chatClientBuilder,
                                ObjectMapper objectMapper, AiModelCaller modelCaller) {
        this.goodsStockClient = goodsStockClient;
        this.chatClient = chatClientBuilder.build();
        this.objectMapper = objectMapper;
        this.modelCaller = modelCaller;
    }

    /**
     * 生成草稿：校验入参 → 取商品快照 → 模型抽取 → 二次校验 → 组装提醒。
     * 描述里缺字段给 400 并列出缺了哪些，不让模型拿默认值糊过去。
     */
    public ActivityDraftVO draft(String tenantId, ActivityDraftRequest request) {
        if (request == null) {
            throw new BizException(Code.PARAM_INVALID, "请求体不能为空");
        }
        String requirement = requireRequirement(request.requirement());
        Long skuId = requireSkuId(request.skuId());
        SkuSnapshotVO goods = requireSnapshot(tenantId, skuId);
        LocalDateTime now = LocalDateTime.now().withNano(0);

        String raw = callModel(requirement, goods, now);
        DraftPayload payload = parse(raw);
        validate(payload, goods, now);

        log.info("生成秒杀活动草稿: tenantId={} skuId={} name={} stock={} window={}~{}",
                tenantId, skuId, payload.activityName(), payload.totalStock(), payload.startAt(), payload.endAt());
        return new ActivityDraftVO(
                goods.getSkuId(),
                goods.getSpuId(),
                goods.getSkuCode(),
                goods.getSpuTitle(),
                goods.getImage(),
                goods.getSpecs(),
                goods.getPrice(),
                payload.activityName(),
                payload.seckillPrice(),
                goods.getPrice().subtract(payload.seckillPrice()),
                payload.totalStock(),
                FIXED_PER_USER_LIMIT,
                payload.startAt(),
                payload.endAt(),
                payload.summary(),
                buildWarnings(payload, goods, now));
    }

    private String requireRequirement(String requirement) {
        if (requirement == null || requirement.isBlank()) {
            throw new BizException(Code.PARAM_INVALID, "活动描述不能为空");
        }
        String trimmed = requirement.trim();
        if (trimmed.length() > MAX_REQUIREMENT_LENGTH) {
            throw new BizException(Code.PARAM_INVALID, "活动描述最长 " + MAX_REQUIREMENT_LENGTH + " 字");
        }
        return trimmed;
    }

    private Long requireSkuId(Long skuId) {
        if (skuId == null || skuId <= 0) {
            throw new BizException(Code.PARAM_INVALID, "SKU不能为空");
        }
        return skuId;
    }

    private SkuSnapshotVO requireSnapshot(String tenantId, Long skuId) {
        Result<SkuSnapshotVO> result;
        try {
            result = goodsStockClient.snapshot(skuId, tenantId);
        } catch (RuntimeException e) {
            log.warn("查询 SKU 快照失败: skuId={}", skuId, e);
            throw new BizException(Code.SYSTEM_ERROR, "商品服务暂不可用，请稍后再试");
        }
        if (result == null || result.getCode() != Code.SUCCESS.getCode() || result.getData() == null) {
            throw new BizException(Code.PARAM_INVALID,
                    result == null ? "商品服务无应答" : result.getMessage());
        }
        SkuSnapshotVO goods = result.getData();
        if (goods.getPrice() == null || goods.getPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(Code.PARAM_INVALID, "商品价格缺失，暂不能创建秒杀活动");
        }
        return goods;
    }

    private String callModel(String requirement, SkuSnapshotVO goods, LocalDateTime now) {
        String raw;
        try {
            raw = modelCaller.call("activity-draft", chatClient.prompt()
                    .system(systemPrompt(now))
                    .user(buildUserPrompt(requirement, goods)));
        } catch (RuntimeException e) {
            log.error("调用大模型生成活动草稿失败: skuId={}", goods.getSkuId(), e);
            throw new BizException(Code.SYSTEM_ERROR, "草稿生成服务暂不可用，请稍后再试");
        }
        if (raw == null || raw.isBlank()) {
            throw new BizException(Code.SYSTEM_ERROR, "草稿生成结果为空，请稍后重试");
        }
        return raw;
    }

    /** 当前时间必须写进提示词：相对时间（下周三、两小时后）没有基准，模型无法换算 */
    private String systemPrompt(LocalDateTime now) {
        return """
                你是秒杀活动的排期助手。根据商家的自然语言描述，抽取一场秒杀活动所需的参数。
                只输出一个 JSON 对象，不要输出解释、前后缀或 Markdown 代码块。对象结构固定为：
                {"activityName":"活动名称，不超过 128 字","seckillPrice":秒杀价数字,"totalStock":活动库存整数,"startAt":"ISO-8601 本地时间","endAt":"ISO-8601 本地时间","summary":"一句话说明这场活动的卖点与节奏"}
                当前时间：%s。相对时间必须基于当前时间换算成绝对时间，格式如 2026-11-04T20:00:00。
                商家没提到的字段给 null，不要猜测；不要编造商品价格与库存。
                """.formatted(now);
    }

    private String buildUserPrompt(String requirement, SkuSnapshotVO goods) {
        return "商家描述：" + requirement + "\n"
                + "商品标题：" + goods.getSpuTitle() + "\n"
                + "SKU 编码：" + goods.getSkuCode() + "\n"
                + "商品原价：" + goods.getPrice() + "\n"
                + "商品规格：" + (goods.getSpecs() == null || goods.getSpecs().isEmpty() ? "无" : goods.getSpecs()) + "\n"
                + "请抽取活动参数。";
    }

    private DraftPayload parse(String raw) {
        String json = extractJsonObject(raw);
        try {
            JsonNode root = objectMapper.readTree(json);
            return new DraftPayload(
                    text(root, "activityName"),
                    decimal(root, "seckillPrice"),
                    integer(root, "totalStock"),
                    dateTime(root, "startAt"),
                    dateTime(root, "endAt"),
                    text(root, "summary"));
        } catch (Exception e) {
            log.error("模型返回的活动草稿无法解析: raw={}", raw, e);
            throw new BizException(Code.SYSTEM_ERROR, "草稿生成结果格式异常，请稍后重试");
        }
    }

    /** 只认第一个 { 到最后一个 }：围栏与前后说明一并丢弃 */
    private String extractJsonObject(String raw) {
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            log.error("模型返回内容不含 JSON 对象: raw={}", raw);
            throw new BizException(Code.SYSTEM_ERROR, "草稿生成结果格式异常，请稍后重试");
        }
        return raw.substring(start, end + 1);
    }

    private String text(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        String value = node.asText().trim();
        return value.isEmpty() ? null : value;
    }

    private BigDecimal decimal(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.decimalValue();
        }
        try {
            return new BigDecimal(node.asText().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Integer integer(JsonNode root, String field) {
        JsonNode node = root.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isIntegralNumber()) {
            return node.intValue();
        }
        try {
            return Integer.valueOf(node.asText().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private LocalDateTime dateTime(JsonNode root, String field) {
        String value = text(root, field);
        if (value == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException first) {
            // 模型偶尔会给 "2026-11-04 20:00:00"，空格分隔也接住
            try {
                return LocalDateTime.parse(value.replace(' ', 'T'));
            } catch (DateTimeParseException second) {
                return null;
            }
        }
    }

    /** 与营销创建接口同口径：缺字段直接列出，数值与时间按创建规则卡住，不留给提交时才报错 */
    private void validate(DraftPayload payload, SkuSnapshotVO goods, LocalDateTime now) {
        List<String> missing = new ArrayList<>();
        if (payload.activityName() == null) {
            missing.add("活动名称");
        }
        if (payload.seckillPrice() == null) {
            missing.add("秒杀价");
        }
        if (payload.totalStock() == null) {
            missing.add("活动库存");
        }
        if (payload.startAt() == null) {
            missing.add("开始时间");
        }
        if (payload.endAt() == null) {
            missing.add("结束时间");
        }
        if (!missing.isEmpty()) {
            throw new BizException(Code.PARAM_INVALID,
                    "活动描述缺少这些信息：" + String.join("、", missing) + "，请补充后再试");
        }
        if (payload.activityName().length() > MAX_NAME_LENGTH) {
            throw new BizException(Code.PARAM_INVALID, "活动名称最长 " + MAX_NAME_LENGTH + " 个字符");
        }
        if (payload.seckillPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(Code.PARAM_INVALID, "秒杀价必须大于 0");
        }
        if (payload.seckillPrice().compareTo(goods.getPrice()) >= 0) {
            throw new BizException(Code.PARAM_INVALID,
                    "秒杀价必须低于商品原价 " + goods.getPrice().toPlainString());
        }
        if (payload.totalStock() < 1 || payload.totalStock() > MAX_TOTAL_STOCK) {
            throw new BizException(Code.PARAM_INVALID,
                    "活动库存需在 1 到 " + MAX_TOTAL_STOCK + " 之间");
        }
        if (!payload.endAt().isAfter(payload.startAt())) {
            throw new BizException(Code.PARAM_INVALID, "活动结束时间必须晚于开始时间");
        }
        if (payload.endAt().isBefore(now)) {
            throw new BizException(Code.PARAM_INVALID, "活动结束时间不能早于当前时间");
        }
    }

    /** 不阻断创建、但值得商家确认的项：时长、让利幅度、库存体量、是否立即开抢 */
    private List<String> buildWarnings(DraftPayload payload, SkuSnapshotVO goods, LocalDateTime now) {
        List<String> warnings = new ArrayList<>();
        if (!payload.startAt().isAfter(now)) {
            warnings.add("开始时间早于当前，创建后立即开抢");
        }
        Duration duration = Duration.between(payload.startAt(), payload.endAt());
        if (duration.toMinutes() < 30) {
            warnings.add("活动时长不足 30 分钟，请确认节奏");
        }
        if (duration.toDays() > 7) {
            warnings.add("活动时长超过 7 天，建议缩短以控制运营节奏");
        }
        BigDecimal discountRate = BigDecimal.ONE.subtract(
                payload.seckillPrice().divide(goods.getPrice(), 4, RoundingMode.HALF_UP));
        if (discountRate.compareTo(MIN_DISCOUNT_RATE) < 0) {
            warnings.add("让利不足 10%，对买家吸引力有限");
        }
        if (payload.totalStock() >= LARGE_STOCK_THRESHOLD) {
            warnings.add("单场库存较大，创建时会整批从商品库存圈走，请确认可用库存充足");
        }
        return warnings;
    }

    /** 模型抽取结果的内部载体，字段全部可空，缺什么由 validate 统一列出 */
    private record DraftPayload(String activityName, BigDecimal seckillPrice, Integer totalStock,
                                LocalDateTime startAt, LocalDateTime endAt, String summary) {
    }
}
