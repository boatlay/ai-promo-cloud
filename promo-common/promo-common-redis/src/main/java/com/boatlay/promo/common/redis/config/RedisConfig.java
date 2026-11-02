package com.boatlay.promo.common.redis.config;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;

/**
 * Redis 序列化配置。
 *
 * 不用默认 JDK 序列化的理由：字节流带 \xac\xed 魔数前缀，Redis CLI 里无法肉眼排查，
 * 且跨服务版本升级后反序列化易失败。此处约定：key 用 String、value 用 JSON。
 *
 * 注意：JSON 序列化会把类全限定名写入 \u0040type 字段以还原类型，
 * 因此业务类改包名/类名后，存量缓存数据将无法反序列化，需要主动清理或加版本前缀。
 *
 * 通过自动装配机制注册（各业务服务的组件扫描不含 common 包），且必须排在 Boot
 * 自带 RedisAutoConfiguration 之前：默认的 redisTemplate 一旦先注册（JDK 序列化），
 * 本配置将因 @ConditionalOnMissingBean 跳过而不生效，Redis CLI 里看到的就是带
 * \xac\xed 前缀的乱码。
 */
@AutoConfiguration(before = RedisAutoConfiguration.class)
public class RedisConfig {

    /** 允许业务服务自行声明同类型 Bean 时覆盖默认注册 */
    @Bean
    @ConditionalOnMissingBean
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory factory) {
        RedisTemplate<String, Object> template = new RedisTemplate<>();
        template.setConnectionFactory(factory);

        StringRedisSerializer stringSerializer = new StringRedisSerializer();
        // 默认 Mapper 不带 JSR-310 模块，值里只要有一个 LocalDateTime 就写不出 JSON，抛的是
        // SerializationException 而非 DataAccessException，调用方按"写缓存失败就回滚"的兜底拦不住。
        // 时间统一成 ISO-8601 字符串：键值在 Redis CLI 里可读，回读由 JavaTimeModule 解析。
        GenericJackson2JsonRedisSerializer jsonSerializer = new GenericJackson2JsonRedisSerializer()
                .configure(mapper -> mapper.registerModule(new JavaTimeModule())
                        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS));

        // key / hashKey：String，CLI 直接可读，如 promo:goods:1001
        template.setKeySerializer(stringSerializer);
        template.setHashKeySerializer(stringSerializer);
        // value / hashValue：JSON，对象可读、可还原类型
        template.setValueSerializer(jsonSerializer);
        template.setHashValueSerializer(jsonSerializer);

        template.afterPropertiesSet();
        return template;
    }
}
