package com.boatlay.promo.common.security.perm;

/**
 * 权限缓存 key 构造：全平台 key 的单一事实来源。
 * sys 写缓存、goods 读缓存都从这里取，避免前缀改一处漏一处。
 */
public final class PermCacheKeys {

    private PermCacheKeys() {
    }

    /** 用户权限集合的 key 前缀 */
    public static final String USER_PERMS_PREFIX = "promo:sys:perms:";

    /** 用户权限集合的完整 key */
    public static String userKey(Long userId) {
        return USER_PERMS_PREFIX + userId;
    }
}
