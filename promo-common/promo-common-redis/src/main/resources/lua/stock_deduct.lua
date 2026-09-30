-- stock_deduct.lua 秒杀库存预扣减
-- KEYS[1]: 库存键，如 promo:seckill:stock:1001
-- ARGV[1]: 本次扣减数量，通常为 1
-- 返回值: -1 库存不存在 | -2 库存不足 | 其余为扣减后的剩余库存

local stock = tonumber(redis.call('GET', KEYS[1]))

if stock == nil then
    return -1
end

if stock < tonumber(ARGV[1]) then
    return -2
end

return redis.call('DECRBY', KEYS[1], ARGV[1])
