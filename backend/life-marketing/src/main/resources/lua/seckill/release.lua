-- 在途订单消费完再重建快照，禁止把未落库的预扣重新售出。
if redis.call('SCARD', KEYS[3]) > 0 then return 0 end
-- 代次保护正在冷启动的旧查询。活动键不存在或已过期时也不直接加库存。
redis.call('SET', KEYS[2], ARGV[1], 'EX', 86400)
redis.call('DEL', KEYS[1])
return 1
