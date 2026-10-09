package com.boatlay.promo.sys;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * 系统与租户服务启动类：RBAC、商家管理、多租户数据隔离入口。
 */
@SpringBootApplication
@EnableDiscoveryClient
public class PromoSysApplication {

    public static void main(String[] args) {
        SpringApplication.run(PromoSysApplication.class, args);
    }
}
