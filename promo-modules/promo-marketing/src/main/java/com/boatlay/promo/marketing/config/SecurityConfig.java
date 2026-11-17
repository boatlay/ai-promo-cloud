package com.boatlay.promo.marketing.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 营销服务自身的 Spring Security 开关。
 *
 * 与订单、商品服务同一套分工：token 在网关校验，网关解析后注入
 * X-User-Id / X-Tenant-Id 并覆盖客户端自传值，本服务不重复验签，
 * /marketing/** 全部放行；接口权限由 PermissionInterceptor 按注解判定。
 * 缺少本配置时 Spring Security 的默认规则会让所有请求吃 401。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.csrf(csrf -> csrf.disable())
            .sessionManagement(session ->
                    session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                    .anyRequest().permitAll());
        return http.build();
    }
}
