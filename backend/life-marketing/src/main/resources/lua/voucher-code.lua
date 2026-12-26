-- 同一订单只保留一个有效码，刷新后旧码立即失效，碰撞时由调用方重新选号。
if redis.call('EXISTS',KEYS[2]) == 1 then return 0 end
local previous = redis.call('GET',KEYS[1])
if previous and redis.call('GET',ARGV[3] .. previous) == ARGV[1] then
    redis.call('DEL',ARGV[3] .. previous)
end
redis.call('SET',KEYS[1],ARGV[2],'EX',300)
redis.call('SET',KEYS[2],ARGV[1],'EX',300)
return 1
