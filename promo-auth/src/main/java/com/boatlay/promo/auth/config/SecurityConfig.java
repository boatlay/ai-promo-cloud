package com.boatlay.promo.auth.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * 认证中心自身的 Spring Security 开关。
 *
 * 本服务的职责是"发 token"，不是"验 token"——验 token 在网关做过，
 * 这里再验一遍等于自己拦自己。因此 /auth/** 全部放行（登录、注册本就免登），
 * 其余路径交给默认认证，会话创建为 NONE（无状态，纯 token 模式）。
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
                    .requestMatchers("/auth/**").permitAll()
                    .anyRequest().authenticated());
        return http.build();
    }
}
