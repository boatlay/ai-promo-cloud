package com.boatlay.promo.ai.tool;

import com.boatlay.promo.api.marketing.SeckillActivityClient;
import com.boatlay.promo.api.marketing.dto.SeckillActivitySummaryVO;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/**
 * 营销规则工具：把秒杀业务的"硬规则"注册成大模型可调用的函数。
 *
 * <p>为什么用 Function Calling 而不是把规则塞进提示词：
 * 规则写在 prompt 里模型只是"转述"，塞进工具模型才是"查询"——
 * 规则变更只改这一处代码，不用回归调 prompt，也不会出现模型记错规则的幻觉。
 *
 * <p>spring-ai 1.0.0-M6 起支持 @Tool 声明式工具：方法级注解即一个工具，
 * description 决定模型"何时该调用它"，措辞要写清适用场景而不是复述方法名；
 * 调用侧 ChatClient.prompt().tools(promoRuleTool) 按对象反射收集所有 @Tool 方法，
 * 入参若是结构化类型，框架据其字段生成 JSON Schema 交给模型填参。
 *
 * <p>本类按请求构造而不做单例 Bean：工具方法由框架反射调用，拿不到请求头，
 * 而实况查询必须带上当前租户。租户只能由调用方在构造时锁定，也绝不能放进工具入参——
 * 那等于把"查别家数据"的开关交给模型。
 */
public class PromoRuleTool {

    private static final Logger log = LoggerFactory.getLogger(PromoRuleTool.class);

    private final SeckillActivityClient activityClient;

    /** 本轮问答所属租户，为空时只作答通用规则，不查任何活动数据 */
    private final String tenantId;

    /**
     * 显式构造器注入：本模块不引 lombok，与 AiChatController 同一写法。
     */
    public PromoRuleTool(SeckillActivityClient activityClient, String tenantId) {
        this.activityClient = activityClient;
        this.tenantId = tenantId;
    }

    /**
     * 函数入参：结构化类型，框架据此生成 JSON Schema 交给模型填参。
     *
     * @param activityId 活动ID，可为空；提供时给出针对性结论
     */
    public record ActivityRuleRequest(Long activityId) {
    }

    /**
     * 活动状态机与配套规则说明，供模型回答"活动为什么不能改/不能取消"这类问题。
     */
    @Tool(description = "查询秒杀活动的状态流转与操作规则；提供活动ID时还会带上该活动的实时状态、剩余额度与能否抢购。当用户询问活动能否编辑、能否取消、为何抢购失败、还剩多少或现在能否抢时使用")
    public String explainActivityRules(
            @ToolParam(required = false, description = "活动ID，可为空；提供时结合该活动的实时数据给出针对性结论，不提供则只给通用规则说明") ActivityRuleRequest request) {

        StringBuilder sb = new StringBuilder();
        sb.append("秒杀活动规则：\n");
        sb.append("1. 状态定义：1=进行中，2=已结束，3=已取消。\n");
        sb.append("2. 修改约束：仅未开始的活动可改排期与价格；进行中活动只能追加库存，不能改秒杀价——已按原价快照下过的订单会与实际价格对不上。\n");
        sb.append("3. 取消约束：进行中活动取消时会释放未售完的圈定库存（stock-unlock），已成功订单不受影响。\n");
        sb.append("4. 抢购失败常见原因：库存已抢完、超出每人限购件数、活动未开始或已结束。\n");
        sb.append("5. 价格口径：秒杀页与下单价格均取建活动时的商品快照，商品后续改价不影响活动价。\n");

        if (request != null && request.activityId() != null) {
            sb.append("\n").append(liveActivitySummary(request.activityId()));
        }
        return sb.toString();
    }

    /**
     * 查这场活动的实况并拼成人话：状态、实时余量、价格、时间窗口与当前能否抢购。
     * 数据来自营销服务的只读内部接口；取数失败不打断问答——退回到只给通用规则并说明没查到，
     * 免得一次 RPC 抖动就让模型整轮回答崩掉，或反过来凭空编出一份活动数据。
     */
    private String liveActivitySummary(Long activityId) {
        if (tenantId == null || tenantId.isBlank()) {
            return "本次请求未带租户身份，活动 " + activityId + " 的实时数据不予查询，以上仅为通用规则。";
        }
        try {
            Result<SeckillActivitySummaryVO> result = activityClient.summary(activityId, tenantId);
            if (result == null || result.getCode() != Code.SUCCESS.getCode() || result.getData() == null) {
                return "活动 " + activityId + " 未查询到实时数据（"
                        + (result == null ? "营销服务无应答" : result.getMessage()) + "），以上仅为通用规则。";
            }
            SeckillActivitySummaryVO a = result.getData();
            return "活动 " + a.getActivityId() + "「" + a.getActivityName() + "」实时概况：\n"
                    + "- 状态：" + a.getStatusText() + "\n"
                    + "- 额度：剩余 " + a.getAvailableStock() + " / 共 " + a.getTotalStock()
                    + " 件，每人限购 " + a.getPerUserLimit() + " 件\n"
                    + "- 价格：秒杀价 " + a.getSeckillPrice() + "，原价 " + a.getOriginalPrice() + "\n"
                    + "- 时间窗口：" + a.getStartAt() + " 至 " + a.getEndAt() + "\n"
                    + "- 当前" + (Boolean.TRUE.equals(a.getGrabbable()) ? "可抢购：" : "不可抢购：") + a.getGrabTip();
        } catch (Exception e) {
            log.warn("查询秒杀活动实时概况失败: activityId={} tenantId={}", activityId, tenantId, e);
            return "活动 " + activityId + " 实时数据获取失败（" + e.getMessage() + "），以上仅为通用规则。";
        }
    }
}
