-- seckill_restore.lua 归还秒杀名额：判存在、摘名、加额三步在一个脚本内完成，与预扣脚本对称
-- KEYS[1]: 活动额度键，如 promo:marketing:seckill:stock:1876543210
-- KEYS[2]: 已抢名单键（SET），如 promo:marketing:seckill:bought:1876543210
-- ARGV[1]: 归还数量
-- ARGV[2]: 用户 ID，从名单里摘掉后他可以重新抢这一场
--
-- 返回值:
--   -1 额度键不存在（活动已结束或未预热），本轮不做归还
--   -2 用户不在已抢名单，这份额度此前已经归还过，本次不重复加额
--   其余为归还后的剩余额度
--
-- 顺序必须是先摘名、后加额：摘不到人说明他早就不占名额了（消息重投、producer 重发、
-- 退过又退），此时 INCRBY 等于凭空多造一份额度。反过来先加额再摘名，同一条消息
-- 重复执行一遍就多一份，脚本本身再原子也挡不住。
--
-- "判存在"不能挪回 Java 里用 EXISTS 单独做：判定与 INCRBY 之间活动可能刚好被结束、额度键被摘走，
-- INCRBY 会凭空造出一个不带 TTL 的键，那份额度既不属于任何活动也永不过期。

if redis.call('EXISTS', KEYS[1]) == 0 then
    return -1
end

if redis.call('SREM', KEYS[2], ARGV[2]) == 0 then
    return -2
end

return redis.call('INCRBY', KEYS[1], ARGV[1])
