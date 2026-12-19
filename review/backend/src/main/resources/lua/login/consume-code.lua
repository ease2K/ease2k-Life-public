-- 验证码匹配才删除，避免并发请求重复使用同一个验证码。
if redis.call('get', KEYS[1]) == ARGV[1] then
    return redis.call('del', KEYS[1])
end
return 0
