package com.boatlay.promo.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * API 网关启动类。
 *
 * 技术栈为 WebFlux（响应式），与业务服务的 Servlet 栈不同，
 * 因此本模块不依赖 promo-common-core（其传递引入 starter-web 会与 WebFlux 冲突）。
 */
@SpringBootApplication
@EnableDiscoveryClient
public class PromoGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(PromoGatewayApplication.class, args);
    }
}
