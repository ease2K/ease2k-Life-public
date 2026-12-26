-- 活动结束后保留一天，供库存补偿使用。
local ACTIVITY_RETENTION_SECONDS = 24 * 60 * 60

-- 并发冷启动时仅首个快照生效，避免覆盖其他请求的预扣。
if (redis.call('GET', KEYS[2]) or '') ~= ARGV[4] or redis.call('SCARD', KEYS[3]) > 0 then return 0 end
if redis.call('EXISTS', KEYS[1]) == 0 then
    redis.call('HSET', KEYS[1], 'start', ARGV[1], 'end', ARGV[2], 'stock', ARGV[3])
    redis.call('EXPIREAT', KEYS[1], tonumber(ARGV[2]) + ACTIVITY_RETENTION_SECONDS)
end
return 1
