if redis.call('SISMEMBER', KEYS[1], ARGV[1]) == 1 then return 0 end
local items = cjson.decode(ARGV[3])
redis.call('HINCRBY', KEYS[2], ARGV[4], 1)
if ARGV[4] == 'completedOrders' then
  redis.call('HINCRBY', KEYS[2], 'turnoverFen', ARGV[2])
  for _, item in ipairs(items) do
    redis.call('ZINCRBY', KEYS[3], item.quantity, item.sku)
    redis.call('HSET', KEYS[4], item.sku, item.name)
  end
end
redis.call('SADD', KEYS[1], ARGV[1])
for _, key in ipairs(KEYS) do redis.call('EXPIREAT', key, ARGV[5]) end
return 1
