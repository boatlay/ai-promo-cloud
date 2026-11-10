package com.boatlay.promo.ai.security;

import com.boatlay.promo.api.sys.SysPermClient;
import com.boatlay.promo.common.core.result.Result;
import com.boatlay.promo.common.security.perm.PermCacheKeys;
import com.boatlay.promo.common.security.perm.PermChecker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * AI 服务权限判定：直读 sys 维护的权限缓存，未命中经服务间接口回源，接法与 goods 侧同一套。
 *
 * <p>缓存的唯一写方是 sys，这里只读不回填，避免多个服务各写同一 key 产生协议分歧；
 * Redis 故障降级为直接回源，回源无数据按无权限处理，宁可拒绝不放行。
 */
@Component
public class AiPermChecker implements PermChecker {

    private static final Logger log = LoggerFactory.getLogger(AiPermChecker.class);

    private final RedisTemplate<String, Object> redisTemplate;

    private final SysPermClient sysPermClient;

    public AiPermChecker(RedisTemplate<String, Object> redisTemplate, SysPermClient sysPermClient) {
        this.redisTemplate = redisTemplate;
        this.sysPermClient = sysPermClient;
    }

    @Override
    public boolean hasAnyPerms(Long userId, Collection<String> requiredPerms) {
        return PermChecker.matches(resolvePerms(userId), requiredPerms);
    }

    /** 缓存优先：命中零 RPC，未命中或缓存故障回源 sys。 */
    private Set<String> resolvePerms(Long userId) {
        return readCache(userId).orElseGet(() -> fetchFromSys(userId));
    }

    /**
     * 读权限缓存：协议与写方一致——集合即有效命中（空集合与哨兵均算）；
     * 类型不符是外部写入的脏数据，清掉按未命中处理。
     */
    @SuppressWarnings("unchecked")
    private Optional<Set<String>> readCache(Long userId) {
        String key = PermCacheKeys.userKey(userId);
        try {
            Object cached = redisTemplate.opsForValue().get(key);
            if (cached == null) {
                return Optional.empty();
            }
            if (cached instanceof Set<?> perms) {
                return Optional.of((Set<String>) perms);
            }
            log.warn("权限缓存类型异常，已清除: userId={}", userId);
            redisTemplate.delete(key);
            return Optional.empty();
        } catch (DataAccessException e) {
            log.warn("权限缓存读取失败，降级回源: userId={}", userId, e);
            return Optional.empty();
        }
    }

    /** 回源 sys：data 为空（用户不存在等）按空集处理，比对阶段自然拒绝。 */
    private Set<String> fetchFromSys(Long userId) {
        Result<List<String>> result = sysPermClient.getUserPerms(userId);
        if (result == null || result.getData() == null) {
            return Set.of();
        }
        return new HashSet<>(result.getData());
    }
}
