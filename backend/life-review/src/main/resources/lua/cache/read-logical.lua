-- 原子读取内容和刷新窗口标记，空值缓存到期前无需刷新。
local value = redis.call('get', KEYS[1])
if not value then return nil end
if value ~= '' and redis.call('pttl', KEYS[1]) <= tonumber(ARGV[1]) then
    return '1' .. value
end
return '0' .. value
