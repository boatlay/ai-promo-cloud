package com.boatlay.promo.marketing.config;

import com.boatlay.promo.common.security.perm.PermissionInterceptor;
import com.boatlay.promo.marketing.security.MarketingPermChecker;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 配置：注册接口权限拦截器，覆盖本服务全部 /marketing 接口。
 * 拦截器与判定实现均为手动构造——公共包不注册 Bean，判定来源由本服务决定。
 *
 * <p>与订单、商品服务踩过同一个坑：MarketingPermChecker 经 Feign 回源 sys，
 * Feign 自动装配又依赖 WebMvc 基础设施，若在本配置类构造期就把它拉起来会形成循环。
 * @Lazy 注入代理，把 bean 解析推迟到首次拦截发生时。
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final MarketingPermChecker marketingPermChecker;

    public WebMvcConfig(@Lazy MarketingPermChecker marketingPermChecker) {
        this.marketingPermChecker = marketingPermChecker;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new PermissionInterceptor(marketingPermChecker))
                .addPathPatterns("/marketing/**");
    }
}
