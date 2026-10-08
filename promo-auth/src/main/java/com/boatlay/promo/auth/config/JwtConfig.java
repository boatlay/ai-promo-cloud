package com.boatlay.promo.auth.config;

import com.boatlay.promo.common.security.util.JwtUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * JwtUtil 装配：密钥与有效期来自 yml，本类是它们唯一的消费出口。
 * JwtUtil 本身保持纯 Java 不依赖 Spring，由这里负责纳入容器。
 */
@Configuration
public class JwtConfig {

    @Bean
    public JwtUtil jwtUtil(@Value("${promo.security.jwt-secret}") String secret,
                           @Value("${promo.security.jwt-ttl-seconds}") long ttlSeconds) {
        return new JwtUtil(secret, ttlSeconds);
    }
}
