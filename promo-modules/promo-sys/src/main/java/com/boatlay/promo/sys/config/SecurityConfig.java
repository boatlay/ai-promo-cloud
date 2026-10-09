package com.boatlay.promo.sys.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 系统服务自身的 Spring Security 开关。
 *
 * 本服务的职责是"被调"，不是"验 token"——token 在网关已校验，
 * 网关解析后注入 X-User-Id / X-Tenant-Id 并覆盖客户端自传值，
 * 这里再验一遍等于自己拦自己。因此 /sys/** 全部放行，
 * 身份一律以网关透传的 Header 为准；会话创建为 NONE（无状态，纯 token 模式）。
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
