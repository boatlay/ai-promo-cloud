package com.boatlay.promo.marketing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 营销与秒杀服务启动类：秒杀活动配置、Redis 预扣减与异步下单。
 * 定时任务负责活动到期收口与中断创建清理，两件事都以库内状态为准，不依赖外部消息。
 *
 * <p>Feign 扫描包含订单包：下单投递结果不明时，对账要按 orderId 回访订单服务确认是否落单。
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableScheduling
@EnableFeignClients(basePackages = {"com.boatlay.promo.api.goods", "com.boatlay.promo.api.sys",
        "com.boatlay.promo.api.order"})
public class PromoMarketingApplication {

    public static void main(String[] args) {
        SpringApplication.run(PromoMarketingApplication.class, args);
    }
}
