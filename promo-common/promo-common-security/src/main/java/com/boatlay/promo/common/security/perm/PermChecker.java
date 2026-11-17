package com.boatlay.promo.common.security.perm;

import java.util.Collection;
import java.util.Set;

/**
 * 权限判定接口：拦截器只依赖本接口，各服务自行实现判定来源
 * （sys 走本地缓存回源，goods 走缓存 + Feign 回源）。
 */
public interface PermChecker {

    /** 超管哨兵：权限集合中出现该值即拥有全部权限，不依赖授权数据 */
    String ALL_PERMS = "*";

    /**
     * 判断用户是否拥有任一指定权限。
     * 用户不存在或无权限统一返回 false，不暴露具体原因。
     */
    boolean hasAnyPerms(Long userId, Collection<String> requiredPerms);

    /** 权限比对：哨兵短路 + 命中任一即通过，缓存读取与判定方共用同一套语义。 */
    static boolean matches(Set<String> perms, Collection<String> requiredPerms) {
        return perms.contains(ALL_PERMS) || perms.stream().anyMatch(requiredPerms::contains);
    }
}
