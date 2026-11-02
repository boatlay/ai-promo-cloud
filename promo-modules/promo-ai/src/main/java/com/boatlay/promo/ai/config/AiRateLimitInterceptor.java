package com.boatlay.promo.ai.config;

import com.boatlay.promo.common.core.exception.BizException;
import com.boatlay.promo.common.core.result.Code;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;

/**
 * AI 接口限流：按调用方计固定窗口次数，超限直接拦在 Controller 之前。
 *
 * <p>为什么必须限流：这些接口每次都打大模型，按 token 计费。前端一个写错的重试循环
 * 或者一段脚本就能把额度烧完，而这类请求在业务上全都"合法"，只能靠频次拦。
 *
 * <p>为什么用固定窗口而不是滑动窗口：实现只有 INCR + EXPIRE 两条命令，原子且好排查，
 * 代价是窗口边界处可能放过接近两倍的请求。这里的目的是拦住失控的调用方，不是做精确的流量整形。
 *
 * <p>Redis 故障时放行：限流是保护成本，不是业务正确性。计数服务不可用不该把整个 AI 入口打死，
 * 记一条 warn 让运维能发现即可。
 */
@Component
public class AiRateLimitInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(AiRateLimitInterceptor.class);

    /** 计数键：一个调用方一条，窗口过期自然清零 */
    private static final String KEY_PREFIX = "promo:ai:rate:";

    private final StringRedisTemplate stringRedisTemplate;

    /** 单窗口允许的请求数，0 表示不限流 */
    private final int limit;

    private final Duration window;

    public AiRateLimitInterceptor(StringRedisTemplate stringRedisTemplate,
                                  @Value("${promo.ai.rate-limit.limit:30}") int limit,
                                  @Value("${promo.ai.rate-limit.window-seconds:60}") long windowSeconds) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.limit = limit;
        this.window = Duration.ofSeconds(windowSeconds);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (limit <= 0) {
            return true;
        }

        String subject = resolveSubject(request);
        String key = KEY_PREFIX + subject;
        Long count;
        try {
            count = stringRedisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                stringRedisTemplate.expire(key, window);
            }
        } catch (RuntimeException e) {
            log.warn("AI 接口限流计数失败，本轮放行: subject={}", subject, e);
            return true;
        }

        if (count != null && count > limit) {
            log.warn("AI 接口触发限流: subject={} count={} limit={} window={}s",
                    subject, count, limit, window.toSeconds());
            throw new BizException(Code.TOO_MANY_REQUESTS,
                    "请求过于频繁，请 " + window.toSeconds() + " 秒后再试");
        }
        return true;
    }

    /**
     * 调用方粒度：优先进来的用户，其次租户，最后来源 IP。
     * 用户维度能挡住单个账号的循环；只有租户时挡住整个商家；连租户都没有（直连冒烟）按 IP 兜底。
     */
    private String resolveSubject(HttpServletRequest request) {
        String userId = request.getHeader("X-User-Id");
        if (userId != null && !userId.isBlank()) {
            return "u" + userId;
        }
        String tenantId = request.getHeader("X-Tenant-Id");
        if (tenantId != null && !tenantId.isBlank()) {
            return "t" + tenantId;
        }
        return "ip" + request.getRemoteAddr();
    }
}
