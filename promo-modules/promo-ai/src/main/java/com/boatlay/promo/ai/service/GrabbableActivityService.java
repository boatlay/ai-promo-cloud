package com.boatlay.promo.ai.service;

import com.boatlay.promo.ai.dto.GrabbableActivitiesVO;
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

import java.util.List;

/**
 * 可抢活动问答：先取本租户此刻真的能抢的活动清单，再让模型挑重点给提醒。
 *
 * <p>清单由营销侧按"进行中 + 时间窗口内 + 还有余量"过滤，这里不重复判定规则；
 * 模型只在同一份清单上组织语言，没有活动时直接给固定说明，不空跑一次大模型。
 */
@Service
public class GrabbableActivityService {

    private static final Logger log = LoggerFactory.getLogger(GrabbableActivityService.class);

    private static final String SYSTEM_PROMPT = """
            你是资深营销运营副驾驶，面向商家推荐当前最值得关注的秒杀活动。
            只依据给出的活动清单作答，不得编造清单里没有的活动或数字。
            挑 1-2 场重点，用 2-3 句话提醒库存、价格或限购，不要逐条罗列全部字段，不要客套话。
            """;

    private final SeckillActivityClient activityClient;

    private final ChatClient chatClient;

    private final AiModelCaller modelCaller;

    public GrabbableActivityService(SeckillActivityClient activityClient, ChatClient.Builder chatClientBuilder,
                                    AiModelCaller modelCaller) {
        this.activityClient = activityClient;
        this.chatClient = chatClientBuilder.build();
        this.modelCaller = modelCaller;
    }

    /**
     * 列出本租户当前可抢的活动并给出模型提醒。营销服务不可达给 500，业务失败给 400。
     */
    public GrabbableActivitiesVO list(String tenantId) {
        List<SeckillActivitySummaryVO> activities = requireGrabbable(tenantId);
        if (activities.isEmpty()) {
            return new GrabbableActivitiesVO(0, activities, "当前没有进行中且仍有余量的秒杀活动。");
        }
        String advice = modelCaller.call("grabbable-activities", chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(buildUserPrompt(activities)));
        log.info("可抢活动问答 tenantId={} count={}", tenantId, activities.size());
        return new GrabbableActivitiesVO(activities.size(), activities, advice);
    }

    private List<SeckillActivitySummaryVO> requireGrabbable(String tenantId) {
        Result<List<SeckillActivitySummaryVO>> result;
        try {
            result = activityClient.listGrabbable(tenantId);
        } catch (RuntimeException e) {
            log.warn("查询可抢活动失败: tenantId={}", tenantId, e);
            throw new BizException(Code.SYSTEM_ERROR, "营销服务暂不可用，请稍后再试");
        }
        if (result == null || result.getCode() != Code.SUCCESS.getCode()) {
            throw new BizException(Code.PARAM_INVALID,
                    result == null ? "营销服务无应答" : result.getMessage());
        }
        return result.getData() == null ? List.of() : result.getData();
    }

    /** 清单逐条摊平，模型据此挑重点；字段与营销侧概况一一对应，不做二次推导 */
    private String buildUserPrompt(List<SeckillActivitySummaryVO> activities) {
        StringBuilder sb = new StringBuilder("当前可抢活动（共 ").append(activities.size()).append(" 场）：\n");
        for (SeckillActivitySummaryVO a : activities) {
            sb.append("- ").append(a.getActivityName())
                    .append("，剩余 ").append(a.getAvailableStock()).append("/").append(a.getTotalStock()).append(" 件")
                    .append("，秒杀价 ").append(a.getSeckillPrice())
                    .append("，每人限购 ").append(a.getPerUserLimit()).append(" 件")
                    .append("，截至 ").append(a.getEndAt())
                    .append("\n");
        }
        sb.append("请挑重点给出提醒。");
        return sb.toString();
    }
}
