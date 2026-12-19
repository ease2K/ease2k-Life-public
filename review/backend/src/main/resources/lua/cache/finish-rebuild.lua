-- 更新已撤销本次回填资格时丢弃旧结果，空字符串仍按短期空值写入。
if redis.call('get', KEYS[1]) ~= ARGV[1] then return 0 end
redis.call('set', KEYS[2], ARGV[2], 'PX', ARGV[3])
return redis.call('del', KEYS[1])
