package com.boatlay.promo.auth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * 认证中心启动类：登录校验、JWT 签发、多租户 RBAC 鉴权入口。
 */
@SpringBootApplication
@EnableDiscoveryClient
public class PromoAuthApplication {

    public static void main(String[] args) {
        SpringApplication.run(PromoAuthApplication.class, args);
    }
}
