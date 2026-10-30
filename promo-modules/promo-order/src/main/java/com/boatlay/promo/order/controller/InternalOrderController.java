package com.boatlay.promo.order.controller;

import com.boatlay.promo.api.order.dto.ActivityOrderStatsVO;
import com.boatlay.promo.api.order.dto.OrderBriefVO;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 服务间内部接口：订单只读简报，调用方是 AI 服务而非用户。
 * 网关只路由 /auth、/sys、/goods、/order、/marketing、/ai 六个前缀，/internal 外部访问 404，
 * 仅服务间直连（lb://promo-order）可达；权限拦截器覆盖 /order/**，此处不经过，也无需 @RequiresPerms。
 */
@Slf4j
@RestController
@RequestMapping("/internal")
@RequiredArgsConstructor
public class InternalOrderController {

    private final OrderService orderService;

    /**
     * 订单简报：状态、金额、关键时间点，状态文案由本服务翻译好带出。
     * 租户与买家都由服务间透传的头指定，三条件一起下推；不属于该租户或不是本人订单均按不存在处理。
     * 200    成功，data 为订单简报
     * 400    订单不存在、不属于该租户或不是该买家的单
     */
    @GetMapping("/orders/{orderNo}")
    public Result<OrderBriefVO> brief(@PathVariable String orderNo,
                                      @RequestHeader("X-Tenant-Id") String tenantId,
                                      @RequestHeader("X-User-Id") Long buyerId) {
        return Result.ok(orderService.briefByOrderNo(orderNo, tenantId, buyerId));
    }

    /**
     * 活动维度的订单统计：一场秒杀的下单量、成交额、去重买家与弃单分布。
     * 租户由服务间透传的 X-Tenant-Id 指定，只统计该租户名下的订单。
     * 活动 ID 写错或跨租户时返回全零而非报错：活动归属由营销侧的活动概况接口把关。
     * 200    成功，data 为统计结果（无订单时各计数为 0）
     */
    @GetMapping("/orders/activities/{activityId}/stats")
    public Result<ActivityOrderStatsVO> activityStats(@PathVariable Long activityId,
                                                      @RequestHeader("X-Tenant-Id") String tenantId) {
        return Result.ok(orderService.activityStats(activityId, tenantId));
    }
}
