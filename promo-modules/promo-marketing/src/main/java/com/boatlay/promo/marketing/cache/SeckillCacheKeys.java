package com.boatlay.promo.marketing.cache;

/**
 * 秒杀 Redis key 构造：额度过期、防重名单、活动快照的键只从这里出。
 * 前缀 promo:marketing:seckill: 与权限缓存 promo:sys:perms: 同一命名层次，
 * redis-cli 按前缀 scan 就能捞出一个活动的全部键，排查超卖时对得上号。
 */
public final class SeckillCacheKeys {

    private static final String PREFIX = "promo:marketing:seckill:";

    private SeckillCacheKeys() {
    }

    /**
     * 活动剩余额度：原生整数，供 Lua DECRBY 直接做算术。
     * 必须走 StringRedisTemplate 写入——JSON 序列化器一旦给值加上类型包装，
     * DECRBY 会报 value is not an integer，预扣脚本静默失效。
     */
    public static String stockKey(Long activityId) {
        return PREFIX + "stock:" + activityId;
    }

    /** 已抢到额度的用户集合，Lua 内 SISMEMBER 防重、SADD 落名 */
    public static String boughtKey(Long activityId) {
        return PREFIX + "bought:" + activityId;
    }

    /** 活动与商品快照，抢购与落单都读它，峰值不回查商品库 */
    public static String snapshotKey(Long activityId) {
        return PREFIX + "snapshot:" + activityId;
    }

    /**
     * 单次抢购的下单结果，前端轮询只读它，不落库也不查库。
     * 一个 (活动, 用户) 一个键，粒度做到这里才能把轮询的读压力全部留在 Redis。
     */
    public static String resultKey(Long activityId, Long userId) {
        return PREFIX + "result:" + activityId + ":" + userId;
    }
}
