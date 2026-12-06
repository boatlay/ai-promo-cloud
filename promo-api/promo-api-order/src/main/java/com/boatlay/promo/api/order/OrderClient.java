package com.boatlay.promo.api.order;

import com.boatlay.promo.api.order.dto.ActivityOrderStatsVO;
import com.boatlay.promo.api.order.dto.OrderBriefVO;
import com.boatlay.promo.common.core.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;

/**
 * 订单只读客户端：按订单号取一份订单简报（状态、金额、关键时间点）。
 * 供 AI 服务回答"这一单现在到哪一步、我接下来要做什么"这类需要真实状态的问题。
 *
 * <p>服务间直连（lb://promo-order），对应订单服务的内部接口，网关无 /internal 路由、外部不可达。
 * 租户与买家两个身份都经请求头透传：租户定店铺，买家定本人，订单侧两个条件一起下推，
 * 别人的单与本店铺没有的单应答一致。
 */
@FeignClient(name = "promo-order", path = "/internal")
public interface OrderClient {

    /**
     * 订单简报：按订单号 + 买家定位，statusText 由订单服务翻译好带出。
     * 400 表示订单不存在或不是该买家的单。
     */
    @GetMapping("/orders/{orderNo}")
    Result<OrderBriefVO> brief(@PathVariable("orderNo") String orderNo,
                               @RequestHeader("X-User-Id") Long buyerId);

    /**
     * 按订单 ID 查简报：抢购对账用，订单号是营销侧下单后才知道的，这里只有一个预生成 ID。
     * 400（业务码）表示这单没落成——对账据此判定消息是否真的投出去了；
     * 调用方只把它当存在性判据，不展示给用户。
     */
    @GetMapping("/orders/by-id/{orderId}")
    Result<OrderBriefVO> briefByOrderId(@PathVariable("orderId") Long orderId,
                                        @RequestHeader("X-User-Id") Long buyerId);

    /**
     * 商家侧订单简报：按订单号 + 租户定位，调用方是商家后台的 AI 答疑。
     * 归属只判租户、不比对下单人（客服不是买家本人）；400 表示订单不存在或不属于该租户。
     */
    @GetMapping("/orders/{orderNo}/merchant")
    Result<OrderBriefVO> merchantBrief(@PathVariable("orderNo") String orderNo,
                                       @RequestHeader("X-Tenant-Id") String tenantId);

    /**
     * 活动维度的订单统计：供活动复盘用，一次拿到成交笔数、成交额、去重买家与弃单分布。
     * 活动没有订单、或 ID 与租户对不上时返回全零，不报错——活动归属由营销侧的活动概况接口把关。
     */
    @GetMapping("/orders/activities/{activityId}/stats")
    Result<ActivityOrderStatsVO> activityStats(@PathVariable("activityId") Long activityId,
                                               @RequestHeader("X-Tenant-Id") String tenantId);
}
