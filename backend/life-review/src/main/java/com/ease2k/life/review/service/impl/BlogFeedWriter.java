package com.ease2k.life.review.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.ease2k.life.review.utils.RedisConstants.FEED_KEY;

/**
 * 按审核时确定的笔记编号和时间写入收件箱，重播不会改变原有动态的排名。
 */
@Component
@RequiredArgsConstructor
public class BlogFeedWriter {
    private final StringRedisTemplate redis;
    // 默认不裁剪历史动态，开启容量限制后同分沿用 Redis 字典序。
    @Value("${review.feed.max-entries:0}")
    private int feedLimit;

    /**
     * 一次流水线内可以包含不同笔记的收件人。
     * @param blogId 笔记编号
     * @param fanId 审核时的粉丝编号
     * @param score 审核时固定的毫秒时间戳
     */
    public record Delivery(long blogId, long fanId, long score) {}

    /**
     * 失败时允许整批重放，按相同成员与分数覆盖，裁剪重复执行也保留相同的前若干名。
     * @param batch 本批投递明细
     */
    public void deliver(List<Delivery> batch) {
        redis.executePipelined((RedisCallback<Object>) connection -> {
            for (Delivery item : batch) {
                byte[] key = (FEED_KEY + item.fanId()).getBytes(StandardCharsets.UTF_8);
                byte[] member = Long.toString(item.blogId()).getBytes(StandardCharsets.UTF_8);
                connection.zSetCommands().zAdd(key, item.score(), member);
                if (feedLimit > 0) {
                    connection.zSetCommands().zRemRange(key, 0, -1L - feedLimit);
                }
            }
            return null;
        });
    }
}
