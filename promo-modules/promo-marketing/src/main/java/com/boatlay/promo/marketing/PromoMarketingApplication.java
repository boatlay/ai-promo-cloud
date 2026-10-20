package com.boatlay.promo.marketing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * 营销与秒杀服务启动类：秒杀活动配置、Redis 预扣减与异步下单。
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients(basePackages = {"com.boatlay.promo.api.goods", "com.boatlay.promo.api.sys"})
public class PromoMarketingApplication {

    public static void main(String[] args) {
        SpringApplication.run(PromoMarketingApplication.class, args);
    }
}
