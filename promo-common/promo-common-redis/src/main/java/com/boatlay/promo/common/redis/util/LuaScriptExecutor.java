package com.boatlay.promo.common.redis.util;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lua 脚本执行器：加载 classpath 下的 .lua 文件并提交 Redis 执行。
 * 脚本文本只在首次使用时从 classpath 读取一次，之后走缓存；
 * Redis 侧 Spring 自动先用 EVALSHA（脚本 SHA 缓存）执行，服务端无该缓存时回退 EVAL。
 */
public final class LuaScriptExecutor {

    /** 路径 -> 已编译脚本，避免每次执行都读文件 */
    private static final Map<String, DefaultRedisScript<Long>> SCRIPT_CACHE = new ConcurrentHashMap<>();

    private LuaScriptExecutor() {
    }

    /**
     * 执行返回数字的 Lua 脚本。
     *
     * @param scriptPath classpath 相对路径，如 lua/stock_deduct.lua
     * @param keys       脚本中的 KEYS[1..n]，业务键（集群模式下必须通过此参数传入）
     * @param args       脚本中的 ARGV[1..n]，业务参数
     * @return 脚本返回的数字，脚本返回 nil 时为 null
     */
    @SuppressWarnings("unchecked")
    public static Long execute(RedisTemplate<String, Object> redisTemplate,
                               String scriptPath,
                               List<String> keys,
                               Object... args) {
        DefaultRedisScript<Long> script = (DefaultRedisScript<Long>) SCRIPT_CACHE.computeIfAbsent(
                scriptPath, LuaScriptExecutor::load);
        return redisTemplate.execute(script, keys, args);
    }

    private static DefaultRedisScript<Long> load(String scriptPath) {
        try {
            String text = StreamUtils.copyToString(
                    new ClassPathResource(scriptPath).getInputStream(), StandardCharsets.UTF_8);
            return new DefaultRedisScript<>(text, Long.class);
        } catch (IOException e) {
            throw new IllegalStateException("加载 Lua 脚本失败: " + scriptPath, e);
        }
    }
}
