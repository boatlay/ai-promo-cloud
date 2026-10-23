package com.boatlay.promo.order;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * 订单服务启动类：下单、订单查询与状态流转。
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients(basePackages = {"com.boatlay.promo.api.goods", "com.boatlay.promo.api.sys"})
public class PromoOrderApplication {

    public static void main(String[] args) {
        SpringApplication.run(PromoOrderApplication.class, args);
    }
}
