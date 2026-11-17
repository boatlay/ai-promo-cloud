package com.boatlay.promo.goods.config;

import com.boatlay.promo.common.security.perm.PermissionInterceptor;
import com.boatlay.promo.goods.security.GoodsPermChecker;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 配置：注册接口权限拦截器，覆盖本服务全部 /goods 接口。
 * 拦截器与判定实现均为手动构造——公共包不注册 Bean，判定来源由本服务决定。
 *
 * <p>GoodsPermChecker 通过 Feign 回源 sys，Feign 自动装配又依赖 WebMvc 基础设施，
 * 若在本配置类构造期就把它拉起来会形成循环。@Lazy 注入代理，把 bean 解析推迟到
 * 首次拦截发生时，构造阶段与本依赖解耦。
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final GoodsPermChecker goodsPermChecker;

    public WebMvcConfig(@Lazy GoodsPermChecker goodsPermChecker) {
        this.goodsPermChecker = goodsPermChecker;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new PermissionInterceptor(goodsPermChecker))
                .addPathPatterns("/goods/**");
    }
}
