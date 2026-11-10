package com.boatlay.promo.ai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * AI 智能服务启动类：营销副驾驶 Copilot，大模型调用与 Agent 编排。
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients(basePackages = {"com.boatlay.promo.api.marketing", "com.boatlay.promo.api.order",
        "com.boatlay.promo.api.goods", "com.boatlay.promo.api.sys"})
public class PromoAiApplication {

    public static void main(String[] args) {
        SpringApplication.run(PromoAiApplication.class, args);
    }
}
