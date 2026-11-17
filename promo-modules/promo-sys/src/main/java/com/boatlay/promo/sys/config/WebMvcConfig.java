package com.boatlay.promo.sys.config;

import com.boatlay.promo.common.security.perm.PermChecker;
import com.boatlay.promo.common.security.perm.PermissionInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 配置：注册接口权限拦截器，覆盖本服务全部 /sys 接口。
 * 拦截器与判定实现均为手动构造——公共包不注册 Bean，判定来源由本服务决定。
 */
@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

    private final PermChecker permChecker;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new PermissionInterceptor(permChecker))
                .addPathPatterns("/sys/**");
    }
}
