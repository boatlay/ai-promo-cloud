package com.boatlay.promo.ai.controller;

import com.boatlay.promo.ai.dto.ActivityDiagnosisVO;
import com.boatlay.promo.ai.dto.ActivityDraftApplyRequest;
import com.boatlay.promo.ai.dto.ActivityDraftRequest;
import com.boatlay.promo.ai.dto.ActivityDraftVO;
import com.boatlay.promo.ai.dto.ActivityReviewVO;
import com.boatlay.promo.ai.dto.GrabbableActivitiesVO;
import com.boatlay.promo.ai.dto.MarketingCopyVO;
import com.boatlay.promo.ai.dto.OrderExplainVO;
import com.boatlay.promo.ai.service.ActivityDiagnosisService;
import com.boatlay.promo.ai.service.ActivityDraftApplyService;
import com.boatlay.promo.ai.service.ActivityDraftService;
import com.boatlay.promo.ai.service.ActivityReviewService;
import com.boatlay.promo.ai.service.GrabbableActivityService;
import com.boatlay.promo.ai.service.MarketingCopyService;
import com.boatlay.promo.ai.service.OrderExplainService;
import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.common.security.perm.RequiresPerms;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 营销副驾驶（Copilot）业务接口。
 *
 * <p>与 /ai/chat 的区别：chat 是裸问答冒烟口，这里按业务场景给出确定性的结构化结果——
 * 诊断接口把营销侧真实数据与模型结论一并返回，前端可直接渲染指标卡片 + 建议段落。
 */
@RestController
@RequestMapping("/ai/copilot")
public class CopilotController {

    private final ActivityDiagnosisService diagnosisService;

    private final GrabbableActivityService grabbableActivityService;

    private final OrderExplainService orderExplainService;

    private final MarketingCopyService marketingCopyService;

    private final ActivityDraftService activityDraftService;

    private final ActivityDraftApplyService activityDraftApplyService;

    private final ActivityReviewService activityReviewService;

    public CopilotController(ActivityDiagnosisService diagnosisService,
                             GrabbableActivityService grabbableActivityService,
                             OrderExplainService orderExplainService,
                             MarketingCopyService marketingCopyService,
                             ActivityDraftService activityDraftService,
                             ActivityDraftApplyService activityDraftApplyService,
                             ActivityReviewService activityReviewService) {
        this.diagnosisService = diagnosisService;
        this.grabbableActivityService = grabbableActivityService;
        this.orderExplainService = orderExplainService;
        this.marketingCopyService = marketingCopyService;
        this.activityDraftService = activityDraftService;
        this.activityDraftApplyService = activityDraftApplyService;
        this.activityReviewService = activityReviewService;
    }

    /**
     * 诊断一场秒杀活动。租户由网关注入的 X-Tenant-Id 指定，别家活动按不存在返回 400，
     * 营销服务不可达返回 500。
     */
    @GetMapping("/activities/{activityId}/diagnosis")
    public Result<ActivityDiagnosisVO> diagnose(@PathVariable Long activityId,
                                                @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId) {
        requireTenant(tenantId);
        return Result.ok(diagnosisService.diagnose(activityId, tenantId));
    }

    /**
     * 活动复盘：活动实况 + 活动维度的订单成交统计，再让模型写「结论 / 问题 / 下一步」。
     * 与诊断的区别在于叠加了订单成交事实——诊断看能不能卖，复盘看卖得怎么样。
     */
    @GetMapping("/activities/{activityId}/review")
    public Result<ActivityReviewVO> review(@PathVariable Long activityId,
                                          @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId) {
        requireTenant(tenantId);
        return Result.ok(activityReviewService.review(activityId, tenantId));
    }

    /**
     * 本租户当前可抢的活动清单 + 模型提醒。租户由网关注入的 X-Tenant-Id 指定。
     */
    @GetMapping("/activities/grabbable")
    public Result<GrabbableActivitiesVO> grabbableActivities(
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId) {
        requireTenant(tenantId);
        return Result.ok(grabbableActivityService.list(tenantId));
    }

    /**
     * 订单状态答疑：买家查自己的单。订单归属由订单侧按订单号 + 买家判定，
     * 别人的单与不存在的单应答一致，不暴露他人订单是否存在。
     */
    @GetMapping("/orders/{orderNo}/explain")
    public Result<OrderExplainVO> explainOrder(@PathVariable String orderNo,
                                               @RequestHeader(value = "X-User-Id", required = false) String userId
                                                ) {
        Long buyerId = requireUser(userId);
        return Result.ok(orderExplainService.explain(orderNo, buyerId));
    }

    /**
     * 订单状态答疑（商家侧）：店铺客服/运营查本租户的订单进度。
     * 归属只按订单号 + 租户判定，不比对下单人；跨租户单与不存在应答一致。
     * 权限同订单列表 {@code order:order:list}，无该权限的账号（如纯买家）给 403。
     */
    @GetMapping("/orders/{orderNo}/merchant-explain")
    @RequiresPerms("order:order:list")
    public Result<OrderExplainVO> explainOrderForMerchant(@PathVariable String orderNo,
                                                          @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId) {
        requireTenant(tenantId);
        return Result.ok(orderExplainService.explainForMerchant(orderNo, tenantId));
    }

    /**
     * 营销文案生成：按主题、品类、人群与语气产出多套促销文案。
     * 纯生成，不依赖租户数据；theme 必填，count 默认 3、取值 1 到 5。
     */
    @GetMapping("/marketing/copy")
    public Result<MarketingCopyVO> marketingCopy(
            @RequestParam(value = "theme", required = false) String theme,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "audience", required = false) String audience,
            @RequestParam(value = "tone", required = false) String tone,
            @RequestParam(value = "count", required = false) Integer count) {
        return Result.ok(marketingCopyService.generate(theme, category, audience, tone, count));
    }

    /**
     * 秒杀活动草稿：把商家的一句话描述抽成可提交的活动参数，并按创建规则做前置校验。
     * 只生成草稿，不圈库存、不落库；确认后仍走营销创建接口，权限也在营销侧校验。
     */
    @PostMapping("/marketing/activity-draft")
    public Result<ActivityDraftVO> activityDraft(
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
            @RequestBody(required = false) ActivityDraftRequest request) {
        requireTenant(tenantId);
        return Result.ok(activityDraftService.draft(tenantId, request));
    }

    /**
     * 提交草稿：商家确认后由本服务转交营销创建，活动这一刻才真正落库、圈库存。
     * 身份头原样透传给营销，{@code marketing:seckill:create} 权限仍在营销侧判定。
     */
    @PostMapping("/marketing/activity-draft/apply")
    public Result<Long> applyActivityDraft(
            @RequestHeader(value = "X-User-Id", required = false) String userId,
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
            @RequestBody(required = false) ActivityDraftApplyRequest request) {
        Long operatorId = requireUser(userId);
        requireTenant(tenantId);
        return Result.ok(activityDraftApplyService.apply(tenantId, operatorId, request));
    }

    /**
     * Header 设为非必填再自行校验：框架缺头异常不在全局处理器覆盖范围内，
     * 直接抛会掉进 500 兜底，把"没带身份"这个真实原因掩蔽掉。
     */
    private void requireTenant(String tenantId) {
        if (tenantId == null || tenantId.isBlank()) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
    }

    /** 提交动作要落到具体操作人身上，身份头缺失或不是数字都按未登录处理 */
    private Long requireUser(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new BizException(Code.UNAUTHORIZED, "缺少身份信息 Header，请经网关访问");
        }
        try {
            return Long.valueOf(userId);
        } catch (NumberFormatException e) {
            throw new BizException(Code.UNAUTHORIZED, "用户身份信息非法");
        }
    }
}
