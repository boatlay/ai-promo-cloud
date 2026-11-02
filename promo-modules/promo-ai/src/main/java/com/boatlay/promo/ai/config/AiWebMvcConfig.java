package com.boatlay.promo.ai.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * AI 服务的 Web 层配置。
 *
 * <p>限流只挂在 /ai/** 上：本服务没有别的对外入口，注册全量路径反而会让日后的管理端点
 * （健康检查之类）也吃这份额度。
 */
@Configuration
public class AiWebMvcConfig implements WebMvcConfigurer {

    private final AiRateLimitInterceptor rateLimitInterceptor;

    public AiWebMvcConfig(AiRateLimitInterceptor rateLimitInterceptor) {
        this.rateLimitInterceptor = rateLimitInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(rateLimitInterceptor).addPathPatterns("/ai/**");
    }
}
