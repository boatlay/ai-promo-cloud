package com.boatlay.promo.common.core.config;

import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * JSON 序列化约定：Long 一律输出为字符串。
 *
 * <p>主键由雪花算法生成，19 位十进制超出 JavaScript Number 的安全整数范围（2^53-1），
 * 前端拿到数字时末位已经被抹掉，再回传就查不到原记录。统一按字符串输出后，前端把主键
 * 当作不透明标识使用即可，金额、数量、状态这类业务数值仍然是数字。
 *
 * <p>只改序列化方向：Jackson 本就能把数字字符串还原成 Long，请求体与服务间调用不受影响。
 *
 * <p>通过自动装配机制注册，且必须排在 JacksonAutoConfiguration 之前，
 * 定制器才来得及参与各服务 ObjectMapper 的构建。
 */
@AutoConfiguration(before = JacksonAutoConfiguration.class)
public class JacksonConfig {

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer longToStringCustomizer() {
        return builder -> {
            SimpleModule module = new SimpleModule("LongToStringModule");
            module.addSerializer(Long.class, ToStringSerializer.instance);
            module.addSerializer(Long.TYPE, ToStringSerializer.instance);
            builder.modulesToInstall(module);
        };
    }
}
