package com.boatlay.promo.goods;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * 商品服务启动类：商品 CRUD、类目管理、图片存储与检索入口。
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients(basePackages = "com.boatlay.promo.api.sys")
public class PromoGoodsApplication {

    public static void main(String[] args) {
        SpringApplication.run(PromoGoodsApplication.class, args);
    }
}
