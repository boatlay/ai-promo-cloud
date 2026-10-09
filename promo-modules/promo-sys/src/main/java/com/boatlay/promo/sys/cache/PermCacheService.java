package com.boatlay.promo.sys.cache;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.boatlay.promo.sys.entity.RoleMenu;
import com.boatlay.promo.sys.entity.UserRole;
import com.boatlay.promo.sys.mapper.RoleMenuMapper;
import com.boatlay.promo.sys.mapper.UserRoleMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 用户权限缓存：以 userId 维度缓存权限标识集合，把鉴权的 4 表联查降为一次内存读。
 * <p>
 * 协议约定：集合中出现哨兵 "*" 表示超管（拥有全部权限）；空集合同样是有效缓存值
 * （防穿透——表示用户确实无任何权限），与"未命中"用 Optional 区分。
 * <p>
 * 失效协议：授权变更的写路径必须调用对应的 evict 方法精确失效，只清受影响的用户；
 * TTL 30 分钟只负责收敛漏删场景。删除类操作注意先反查后删关联——关联数据一旦删除，
 * 就定位不到受影响的用户。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PermCacheService {

    /** 集合出现该值即视为拥有全部权限 */
    public static final String PERM_ALL = "*";

    private static final String KEY_PREFIX = "promo:sys:perms:";
    private static final Duration TTL = Duration.ofMinutes(30);

    private final RedisTemplate<String, Object> redisTemplate;

    private final UserRoleMapper userRoleMapper;

    private final RoleMenuMapper roleMenuMapper;

    /** 读取缓存：未命中返回 empty；空集合/含*均为有效命中。 */
    @SuppressWarnings("unchecked")
    public Optional<Set<String>> get(Long userId) {
        Object cached = redisTemplate.opsForValue().get(key(userId));
        if (cached == null) {
            return Optional.empty();
        }
        if (cached instanceof Set<?> perms) {
            // 元素恒为 String，由唯一写入口 put() 保证
            return Optional.of((Set<String>) perms);
        }
        // 类型不符只可能是外部写入的脏数据：清掉按未命中处理，重新回源回填
        log.warn("权限缓存类型异常，已清除: userId={}", userId);
        redisTemplate.delete(key(userId));
        return Optional.empty();
    }

    /** 写入缓存：统一拷贝为 LinkedHashSet——Set.of 等不可变实现带类信息写入后无法反序列化。 */
    public void put(Long userId, Collection<String> perms) {
        redisTemplate.opsForValue().set(key(userId), new LinkedHashSet<>(perms), TTL);
    }

    /**
     * 缓存优先加载：命中直接返回，未命中执行 loader 回源并回填。
     *
     * <p>Redis 读写异常一律降级（读失败直接回源、写失败跳过回填）：
     * 权限校验在每个请求的关键链路上，不能因缓存故障导致整体鉴权不可用。
     */
    public Set<String> getOrLoad(Long userId, Supplier<Set<String>> loader) {
        try {
            Optional<Set<String>> cached = get(userId);
            if (cached.isPresent()) {
                return cached.get();
            }
        } catch (DataAccessException e) {
            log.warn("权限缓存读取失败，降级回源: userId={}", userId, e);
        }

        Set<String> loaded = loader.get();
        try {
            put(userId, loaded);
        } catch (DataAccessException e) {
            log.warn("权限缓存回填失败，本次跳过: userId={}", userId, e);
        }
        return loaded;
    }

    /** 精确失效：用户维度——分配角色、删除用户时调用，只清该用户的缓存。 */
    public void evictByUserId(Long userId) {
        evictUsers(List.of(userId));
    }

    /** 精确失效：角色维度——授权或状态变更时调用，反查绑定该角色的用户后清除。 */
    public void evictByRoleId(Long roleId) {
        List<Long> userIds = userRoleMapper.selectList(new LambdaQueryWrapper<UserRole>()
                        .eq(UserRole::getRoleId, roleId)).stream()
                .map(UserRole::getUserId)
                .distinct()
                .toList();
        evictUsers(userIds);
    }

    /**
     * 精确失效：菜单维度——权限标识/状态变更、删除菜单时调用，
     * 沿「菜单 → 角色 → 用户」两级反查。依赖授权关联数据，调用方须在清理关联前执行。
     */
    public void evictByMenuId(Long menuId) {
        List<Long> roleIds = roleMenuMapper.selectList(new LambdaQueryWrapper<RoleMenu>()
                        .eq(RoleMenu::getMenuId, menuId)).stream()
                .map(RoleMenu::getRoleId)
                .distinct()
                .toList();
        if (roleIds.isEmpty()) {
            return;
        }

        List<Long> userIds = userRoleMapper.selectList(new LambdaQueryWrapper<UserRole>()
                        .in(UserRole::getRoleId, roleIds)).stream()
                .map(UserRole::getUserId)
                .distinct()
                .toList();
        evictUsers(userIds);
    }

    /** 批量清除用户权限缓存：Redis 异常仅告警——失效失败由 TTL 兜底，不影响业务写操作。 */
    private void evictUsers(Collection<Long> userIds) {
        if (userIds.isEmpty()) {
            return;
        }
        try {
            redisTemplate.delete(userIds.stream().map(this::key).toList());
            log.info("权限缓存已失效 userIds={}", userIds);
        } catch (DataAccessException e) {
            log.warn("权限缓存失效失败，将由TTL兜底收敛: userIds={}", userIds, e);
        }
    }

    private String key(Long userId) {
        return KEY_PREFIX + userId;
    }
}
