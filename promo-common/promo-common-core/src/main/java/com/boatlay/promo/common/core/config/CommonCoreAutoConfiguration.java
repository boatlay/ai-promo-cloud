package com.boatlay.promo.common.core.config;

import com.boatlay.promo.common.core.exception.GlobalExceptionHandler;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * 公共核心组件自动装配。
 *
 * <p>各服务的组件扫描范围不含 common 包，全局异常处理器如依赖扫描注册会漏掉，
 * 这里通过 Spring Boot 自动装配机制注册，凡引入本模块的 Web 服务即可获得
 * 统一的 Result 异常响应结构。
 */

/** 任何模块只要依赖了 common-core，异常处理器就自动注册，不用改任何启动类 **/
@AutoConfiguration
public class CommonCoreAutoConfiguration {

    /** 允许业务服务自行声明同类型 Bean 时覆盖默认注册 */
    @Bean
    @ConditionalOnMissingBean
    public GlobalExceptionHandler globalExceptionHandler() {
        return new GlobalExceptionHandler();
    }
}
