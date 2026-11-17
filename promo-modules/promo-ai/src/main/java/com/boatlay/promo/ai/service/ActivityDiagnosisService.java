package com.boatlay.promo.ai.service;

import com.boatlay.promo.ai.dto.ActivityDiagnosisVO;
import com.boatlay.promo.ai.support.AiModelCaller;
import com.boatlay.promo.api.marketing.SeckillActivityClient;
import com.boatlay.promo.api.marketing.dto.SeckillActivitySummaryVO;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

/**
 * 活动诊断：先取营销服务的真实活动数据，再让大模型基于这些数据写结论。
 *
 * <p>数据由本服务取好注入提示词，而不是交给模型自己去调工具猜：
 * 诊断要对着事实说，模型只负责组织语言，写错数字的责任边界清楚——
 * 数字全来自营销侧，模型越界编造在提示词里被明确禁止。
 */
@Service
public class ActivityDiagnosisService {

    private static final Logger log = LoggerFactory.getLogger(ActivityDiagnosisService.class);

    private static final String SYSTEM_PROMPT = """
            你是资深营销运营副驾驶，面向商家解读秒杀活动的当前状况。
            只依据给出的事实数据作答，不得编造未提供的数字或活动；数据不足以判断时直说不确定。
            判断只能落在给出的字段上：状态、时间窗口、库存三个口径、价格与能否抢购。
            库存口径固定为总量、已售、剩余，每人限购数只约束单笔数量，不得当作库存引用，
            也不得引入未提供的术语、活动规则、平台政策或合规审查。
            输出分三段：结论、风险、建议，每段一两句话，不要客套话，不要重复罗列原始字段。
            """;

    private final SeckillActivityClient activityClient;

    private final ChatClient chatClient;

    private final AiModelCaller modelCaller;

    public ActivityDiagnosisService(SeckillActivityClient activityClient, ChatClient.Builder chatClientBuilder,
                                    AiModelCaller modelCaller) {
        this.activityClient = activityClient;
        this.chatClient = chatClientBuilder.build();
        this.modelCaller = modelCaller;
    }

    /**
     * 诊断一场秒杀活动：定位活动 → 取实况 → 交给模型生成「结论/风险/建议」。
     * 租户随请求带下去，别家活动在营销侧就按不存在返回；营销服务不可达给 500，
     * 两种情况都不让模型在缺数据时硬答。
     */
    public ActivityDiagnosisVO diagnose(Long activityId, String tenantId) {
        SeckillActivitySummaryVO activity = requireActivity(activityId, tenantId);
        String diagnosis = modelCaller.call("activity-diagnosis", chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(buildUserPrompt(activity)));
        log.info("活动诊断完成: activityId={} tenantId={} grabbable={} availableStock={}",
                activityId, tenantId, activity.getGrabbable(), activity.getAvailableStock());
        return new ActivityDiagnosisVO(
                activity.getActivityId(),
                activity.getActivityName(),
                activity.getStatusText(),
                activity.getTotalStock(),
                activity.getAvailableStock(),
                activity.getGrabbable(),
                activity.getSeckillPrice(),
                activity.getOriginalPrice(),
                diagnosis);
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

    /** 把实况摊平成提示词里的"事实清单"，字段名写清楚，减少模型误解编码含义的空间 */
    private String buildUserPrompt(SeckillActivitySummaryVO a) {
        int total = a.getTotalStock() == null ? 0 : a.getTotalStock();
        int available = a.getAvailableStock() == null ? 0 : a.getAvailableStock();
        int sold = Math.max(total - available, 0);
        int perUserLimit = a.getPerUserLimit() == null ? 1 : a.getPerUserLimit();
        return "活动ID：" + a.getActivityId() + "\n"
                + "活动名称：" + a.getActivityName() + "\n"
                + "状态：" + a.getStatusText() + "\n"
                + "时间窗口：" + a.getStartAt() + " 至 " + a.getEndAt() + "\n"
                // 已售由这里算好：把差值留给模型，它会顺手拿总量减剩余去描述库存，说反的可能性不小
                + "库存：总量 " + total + " 件，已售 " + sold + " 件，剩余 " + available + " 件\n"
                + "价格：秒杀价 " + a.getSeckillPrice() + "，原价 " + a.getOriginalPrice() + "\n"
                + "每人限购：" + perUserLimit + " 件（只约束单笔数量，与库存无关）\n"
                + "当前是否可抢：" + (Boolean.TRUE.equals(a.getGrabbable()) ? "是" : "否")
                + "（" + a.getGrabTip() + "）\n"
                + "请据此给出诊断。";
    }
}
