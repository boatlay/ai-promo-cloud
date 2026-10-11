package com.boatlay.promo.goods.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 商品服务自身的 Spring Security 开关。
 *
 * 与 promo-sys 同一套分工：token 在网关校验，网关解析后注入
 * X-User-Id / X-Tenant-Id 并覆盖客户端自传值，本服务不重复验签，
 * /goods/** 全部放行；会话创建为 NONE（无状态，纯 token 模式）。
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
