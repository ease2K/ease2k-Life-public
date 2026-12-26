-- 订单处理完成后，结果可查询一天。
local RESULT_TTL_SECONDS = 24 * 60 * 60

-- 仅首次结束预占时补偿，过期活动不能重新创建库存。
local activity, buyers, stream, result = unpack(KEYS)
local user, state, group, message = unpack(ARGV)
if redis.call('GET', result) == 'PENDING' then
    if state ~= 'SUCCESS' and redis.call('EXISTS', activity) == 1 then
        -- 库存耗尽时以数据库为准，活动无效时清除缓存，下次请求重新核验。
        if state == 'SOLD_OUT' then
            redis.call('HSET', activity, 'stock', 0)
        elseif state == 'INVALID' then
            redis.call('DEL', activity)
        else
            -- 重复购买时只退回本次预扣，保留原订单的已购标记。
            redis.call('HINCRBY', activity, 'stock', 1)
        end
        if state ~= 'DUPLICATE' then redis.call('SREM', buyers, user) end
    end
    redis.call('SET', result, state, 'EX', RESULT_TTL_SECONDS)
end
-- 重复投递的消息也要确认，避免再次进入待处理列表。
redis.call('SREM', KEYS[5], ARGV[5])
redis.call('XACK', stream, group, message)
redis.call('XDEL', stream, message)
return 1
