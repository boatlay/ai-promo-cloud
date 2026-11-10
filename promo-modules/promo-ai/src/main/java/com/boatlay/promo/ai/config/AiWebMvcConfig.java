package com.boatlay.promo.ai.config;

import com.boatlay.promo.ai.security.AiPermChecker;
import com.boatlay.promo.common.security.perm.PermissionInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * AI 服务的 Web 层配置：注册限流与接口权限两道拦截器，都只挂在 /ai/**。
 *
 * <p>限流只挂在 /ai/** 上：本服务没有别的对外入口，注册全量路径反而会让日后的管理端点
 * （健康检查之类）也吃这份额度。
 *
 * <p>权限拦截按 @RequiresPerms 注解生效，未标注的接口照常放行。AiPermChecker 经 Feign 回源 sys，
 * 而 Feign 自动装配又依赖 WebMvc 基础设施，若在本配置构造期就把它拉起来会形成循环，
 * 故用 @Lazy 注入代理，把 bean 解析推迟到首次拦截发生时。
 */
@Configuration
public class AiWebMvcConfig implements WebMvcConfigurer {

    private final AiRateLimitInterceptor rateLimitInterceptor;

    private final AiPermChecker permChecker;

    public AiWebMvcConfig(AiRateLimitInterceptor rateLimitInterceptor, @Lazy AiPermChecker permChecker) {
        this.rateLimitInterceptor = rateLimitInterceptor;
        this.permChecker = permChecker;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rateLimitInterceptor).addPathPatterns("/ai/**");
        registry.addInterceptor(new PermissionInterceptor(permChecker)).addPathPatterns("/ai/**");
    }
}
