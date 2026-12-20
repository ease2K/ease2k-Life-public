-- 仅首次发号时设置当日计数器的有效期，ARGV[1] 的单位为秒。
local n = redis.call('INCR', KEYS[1])
if n == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
return n
