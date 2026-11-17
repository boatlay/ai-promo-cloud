package com.boatlay.promo.api.marketing;

import com.boatlay.promo.api.marketing.dto.SeckillActivitySummaryVO;
import com.boatlay.promo.common.core.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;

import java.util.List;

/**
 * 秒杀活动只读客户端：按活动 ID 取一份活动概况（状态、余量、价格、时间窗口、此刻能否抢）。
 * 供 AI 服务回答"这场现在能不能抢、还剩多少、为什么不行了"这类需要真实数据的问题。
 *
 * <p>服务间直连（lb://promo-marketing），对应 marketing 的内部接口，网关无该前缀路由、外部不可达。
 * 只读不回写：问答本身不改动活动额度，取数与抢购链路互不影响。
 *
 * <p>contextId 必须与同名的写口区分：Feign 的规范 bean 按 contextId 命名，两个 promo-marketing
 * 撞在一起会让服务启动时直接 BeanDefinitionOverrideException。
 */
@FeignClient(name = "promo-marketing", contextId = "seckillActivityQuery", path = "/internal")
public interface SeckillActivityClient {

    /**
     * 活动概况：状态与剩余额度均为查询当刻的真实值，状态文案与可抢判定由营销侧算好带出。
     * 租户经 X-Tenant-Id 透传，营销侧据此隔离；跨租户与不存在同样返回 400，调用方无从分辨活动是否存在。
     * 额度读不到按 0 给出，不代表活动一定已售罄（也可能是键刚过期）。
     */
    @GetMapping("/seckill/activities/{activityId}")
    Result<SeckillActivitySummaryVO> summary(@PathVariable("activityId") Long activityId,
                                             @RequestHeader("X-Tenant-Id") String tenantId);

    /**
     * 租户当前可抢的活动：进行中、在时间窗口内且仍有余量，按开抢时间正序，最多 20 场；无活动时返回空数组。
     * 租户经 X-Tenant-Id 透传，营销侧据此隔离，不跨租户查。
     */
    @GetMapping("/seckill/grabbable-activities")
    Result<List<SeckillActivitySummaryVO>> listGrabbable(@RequestHeader("X-Tenant-Id") String tenantId);
}
