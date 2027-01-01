-- 活动结束后保留一天的购买记录，供去重和补偿使用。
local BUYERS_RETENTION_SECONDS = 24 * 60 * 60

-- 活动哈希、购买集合、消息流、本人结果。订单号始终作为字符串传递。
local activity, buyers, stream, result = unpack(KEYS)
local user, voucher, id = unpack(ARGV)
local start, finish, stock = unpack(redis.call('HMGET', activity, 'start', 'end', 'stock'))
if not start then return 1 end
-- 以 Redis 时间为准，开始时刻允许抢购，结束时刻起拒绝抢购。
local now = tonumber(redis.call('TIME')[1])
if now < tonumber(start) then return 2 end
if now >= tonumber(finish) then return 3 end
if redis.call('SISMEMBER', buyers, user) == 1 then return 4 end
if tonumber(stock) <= 0 then return 5 end
if redis.call('EXISTS', result) == 1 then return 6 end

-- 先写流，避免流键类型错误时已扣库存。消费者只能在脚本结束后读取消息。
redis.call('XADD', stream, '*', 'user', user, 'voucher', voucher, 'id', id, 'time', now)
redis.call('HINCRBY', activity, 'stock', -1)
redis.call('SADD', buyers, user)
-- 活动缓存丢失时也保留在途订单，消费确认前不从数据库覆盖预扣。
redis.call('SADD', KEYS[5], id)
redis.call('EXPIREAT', KEYS[5], tonumber(finish) + BUYERS_RETENTION_SECONDS)
-- 已购标记保留至活动结束后一天，与活动缓存同时过期。
redis.call('EXPIREAT', buyers, tonumber(finish) + BUYERS_RETENTION_SECONDS)
redis.call('SET', result, 'PENDING')
-- 消费永久失败时也随活动清理受理结果。
redis.call('EXPIREAT', result, tonumber(finish) + BUYERS_RETENTION_SECONDS)
return 0
