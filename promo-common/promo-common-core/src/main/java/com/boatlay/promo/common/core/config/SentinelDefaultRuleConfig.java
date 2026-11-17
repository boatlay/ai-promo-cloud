package com.boatlay.promo.common.core.config;

import com.alibaba.csp.sentinel.slots.system.SystemRule;
import com.alibaba.csp.sentinel.slots.system.SystemRuleManager;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 服务侧默认限流：单机入口总 QPS 闸。
 *
 * <p>系统规则统计整个进程的入口流量，不挑接口，兜的是绕过网关直连、
 * 或网关层放行后仍过载的流量，保护线程池与数据库连接不被拖垮。
 * 阈值走配置项，0 或负数表示不启用；秒杀与 AI 服务阈值放宽，
 * 两者的精细限流分别由 Redis 计费额度与 Lua 库存扣减承担。
 */
@Slf4j
@Component
public class SentinelDefaultRuleConfig {

    /** 单机入口总 QPS，0 或负数表示不启用 */
    private final double totalQps;

    public SentinelDefaultRuleConfig(@Value("${promo.sentinel.qps:200}") double totalQps) {
        this.totalQps = totalQps;
    }

    @PostConstruct
    public void initDefaultRule() {
        if (totalQps <= 0) {
            return;
        }
        SystemRule rule = new SystemRule();
        rule.setQps(totalQps);
        SystemRuleManager.loadRules(List.of(rule));
        log.info("服务侧总闸已注册: qps={}/s", totalQps);
    }
}
