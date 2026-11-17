package com.boatlay.promo.marketing.controller;

import com.boatlay.promo.api.marketing.dto.SeckillActivitySummaryVO;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.marketing.service.SeckillActivityService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 服务间内部接口：秒杀活动的只读概况，调用方是 AI 服务而非用户。
 * 网关只路由 /auth、/sys、/goods、/order、/marketing、/ai 六个前缀，/internal 外部访问 404，
 * 仅服务间直连（lb://promo-marketing）可达；权限拦截器覆盖 /marketing/**，此处不经过，也无需 @RequiresPerms。
 */
@Slf4j
@RestController
@RequestMapping("/internal")
@RequiredArgsConstructor
public class InternalSeckillController {

    private final SeckillActivityService activityService;

    /**
     * 活动概况：状态、实时余量、价格与时间窗口，状态文案与能否抢购由本服务算好带出。
     * 租户由服务间透传的 X-Tenant-Id 指定，跨租户按活动不存在处理。
     * 200    成功，data 为活动概况
     * 400    活动不存在或不属于该租户
     */
    @GetMapping("/seckill/activities/{activityId}")
    public Result<SeckillActivitySummaryVO> summary(@PathVariable Long activityId,
                                                    @RequestHeader("X-Tenant-Id") String tenantId) {
        return Result.ok(activityService.summary(activityId, tenantId));
    }

    /**
     * 租户可抢活动列表：进行中、落在时间窗口内、此刻仍有余量的活动，按开抢时间正序，最多 20 场。
     * 租户由服务间透传的 X-Tenant-Id 指定，调用方是 AI 服务。
     * 200    成功，data 为活动概况数组（可能为空）
     */
    @GetMapping("/seckill/grabbable-activities")
    public Result<List<SeckillActivitySummaryVO>> grabbableActivities(
            @RequestHeader("X-Tenant-Id") String tenantId) {
        return Result.ok(activityService.listGrabbable(tenantId));
    }
}
