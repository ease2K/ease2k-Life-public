-- 仅在首次创建时设置两天有效期，重复访问不延长存储时间。
local fresh = redis.call('EXISTS', KEYS[1]) == 0
redis.call('PFADD', KEYS[1], ARGV[1])
if fresh then redis.call('EXPIRE', KEYS[1], 172800) end
return redis.call('PFCOUNT', KEYS[1])
