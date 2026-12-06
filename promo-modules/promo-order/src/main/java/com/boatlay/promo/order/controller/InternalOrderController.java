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
     * 归属只按下单人判定，buyerId 由服务间透传的 X-User-Id 指定；不是本人订单按不存在处理。
     * 刻意不叠加租户条件：平台商城里订单的 tenant_id 记的是卖家租户，买家账号统一落在默认租户，
     * 带上它会让买家查自己买的别家商品永远落空。
     * 200    成功，data 为订单简报
     * 400    订单不存在或不是该买家的单
     */
    @GetMapping("/orders/{orderNo}")
    public Result<OrderBriefVO> brief(@PathVariable String orderNo,
                                      @RequestHeader("X-User-Id") Long buyerId) {
        return Result.ok(orderService.briefByOrderNo(orderNo, buyerId));
    }

    /**
     * 按订单 ID 查简报：供营销侧做抢购对账。下单消息投递结果不明时，营销侧拿预生成的
     * orderId 来问"这单在不在"，在则名额保留、不在才回补，避免把已投递的单当成失败而超发。
     * 判定维度与买家简报一致：订单 ID + 下单人，不是本人的单应答同不存在。
     * 200    成功，data 为订单简报
     * 400    订单不存在或不是该买家的单
     */
    @GetMapping("/orders/by-id/{orderId}")
    public Result<OrderBriefVO> briefByOrderId(@PathVariable Long orderId,
                                               @RequestHeader("X-User-Id") Long buyerId) {
        return Result.ok(orderService.briefByOrderId(orderId, buyerId));
    }

    /**
     * 商家侧订单简报：状态、金额、关键时间点，归属只按订单号 + 租户判定（不比对下单人）。
     * 供 AI 服务在商家后台答疑调用；调用方是店铺客服而非买家本人。
     * 200    成功，data 为订单简报
     * 400    订单不存在或不属于该租户
     */
    @GetMapping("/orders/{orderNo}/merchant")
    public Result<OrderBriefVO> merchantBrief(@PathVariable String orderNo,
                                              @RequestHeader("X-Tenant-Id") String tenantId) {
        return Result.ok(orderService.briefByOrderNoForMerchant(orderNo, tenantId));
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
