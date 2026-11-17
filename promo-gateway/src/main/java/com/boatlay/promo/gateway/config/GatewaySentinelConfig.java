package com.boatlay.promo.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.GatewayCallbackManager;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.server.ServerResponse;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 网关层 Sentinel：默认流控规则与限流兜底响应。
 *
 * <p>规则随服务启动注册，不依赖控制台在线；阈值走配置项，压测或扩容时调整配置重启即可。
 *
 * <p>兜底响应返回与业务一致的 429 JSON——不注册的话限流命中会走网关默认错误页，
 * 前端拿到的不是业务错误格式，解析失败会误报成系统异常。本模块不能依赖
 * promo-common-core（Servlet 栈与 WebFlux 冲突），故与 AuthGlobalFilter 一样手拼 JSON，
 * 两处响应结构保持一致。
 */
@Configuration
public class GatewaySentinelConfig {

    private static final String BLOCKED_BODY =
            "{\"code\":429,\"message\":\"系统繁忙，请稍后重试\"}";

    /** 普通路由的默认 QPS 上限，0 或负数表示关闭整套默认规则 */
    private final double gatewayQps;

    /** AI 路由的 QPS 上限，单独放宽；0 或负数表示该路由不设闸 */
    private final double aiQps;

    public GatewaySentinelConfig(@Value("${promo.sentinel.qps:100}") double gatewayQps,
                                 @Value("${promo.sentinel.ai-qps:1000}") double aiQps) {
        this.gatewayQps = gatewayQps;
        this.aiQps = aiQps;
    }

    @PostConstruct
    public void initBlockHandler() {
        GatewayCallbackManager.setBlockHandler((exchange, cause) -> ServerResponse
                .status(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(BLOCKED_BODY));
    }

    /**
     * 启动即注册默认流控规则：按路由限 QPS，一处闸口把住所有下游入口。
     *
     * <p>promo-marketing 不设闸：秒杀洪峰由 Redis Lua 预扣吸收，
     * 网关先拦会把正常抢购流量挡在门外，这层保护交给库存维度。
     */
    @PostConstruct
    public void initDefaultRules() {
        if (gatewayQps <= 0) {
            return;
        }
        Set<GatewayFlowRule> rules = new HashSet<>();
        for (String routeId : List.of("promo-auth", "promo-sys", "promo-goods", "promo-order")) {
            rules.add(newGatewayRule(routeId, gatewayQps));
        }
        // AI 路由放宽：用户维度额度由 Redis 限流细管，网关只挡突发洪峰，
        // 阈值设低会抢在按次计费额度之前误伤正常用户
        if (aiQps > 0) {
            rules.add(newGatewayRule("promo-ai", aiQps));
        }
        GatewayRuleManager.loadRules(rules);
    }

    private GatewayFlowRule newGatewayRule(String routeId, double qps) {
        return new GatewayFlowRule(routeId)
                .setGrade(RuleConstant.FLOW_GRADE_QPS)
                .setCount(qps)
                .setIntervalSec(1);
    }
}
