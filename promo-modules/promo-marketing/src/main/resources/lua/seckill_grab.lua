-- seckill_grab.lua 秒杀抢购预扣：防重、判量、扣减、落名四步在一个脚本内完成
-- KEYS[1]: 活动额度键，如 promo:marketing:seckill:stock:1876543210
-- KEYS[2]: 已抢名单键（SET），如 promo:marketing:seckill:bought:1876543210
-- ARGV[1]: 用户 ID，防重的业务唯一标识
-- ARGV[2]: 本次抢购数量，当前固定等于每人限购的 1
-- ARGV[3]: 已抢名单的过期秒数，名单首次创建时补一次 TTL，避免键永久留在内存里
--
-- 返回值:
--   -1 额度键不存在（活动未预热或已结束，抢购入口就该拒绝）
--   -2 额度已售罄
--   -3 该用户已在名单里（一人一份，重复点击不重复扣）
--   其余为扣减后的剩余额度
--
-- 这四步不能拆到 Java 里做：SISMEMBER 与 DECRBY 之间一旦被并发插入，
-- 同一个人就能占两份额度；先查余量再 DECRBY 之间被抢空，就出现扣成负数的超卖。

if redis.call('EXISTS', KEYS[1]) == 0 then
    return -1
end

if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then
    return -3
end

local stock = tonumber(redis.call('GET', KEYS[1]))

if stock == nil then
    return -1
end

if stock < tonumber(ARGV[2]) then
    return -2
end

local remaining = redis.call('DECRBY', KEYS[1], ARGV[2])
redis.call('SADD', KEYS[2], ARGV[1])

if redis.call('TTL', KEYS[2]) == -1 then
    redis.call('EXPIRE', KEYS[2], ARGV[3])
end

return remaining
