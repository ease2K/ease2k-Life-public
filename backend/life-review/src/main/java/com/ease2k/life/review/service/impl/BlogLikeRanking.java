package com.ease2k.life.review.service.impl;

import com.ease2k.life.review.mapper.BlogLikeMapper;
import com.ease2k.life.review.mapper.BlogLikeOutboxMapper;
import com.ease2k.life.review.mapper.BlogLikeOutboxMapper.Task;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

import static com.ease2k.life.review.utils.RedisConstants.BLOG_LIKED_KEY;

/**
 * 仅缓存榜单前五名。每个版本独立写入，旧任务即使晚到也无法覆盖当前版本。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BlogLikeRanking {
    private final BlogLikeMapper likes;
    private final BlogLikeOutboxMapper outbox;
    private final StringRedisTemplate redis;

    // 一次发布完整榜单，按数据库名次计分。占位成员记录人数，区分空榜和未命中。
    private static final DefaultRedisScript<Long> PUBLISH = new DefaultRedisScript<>("""
            redis.call('DEL', KEYS[1])
            redis.call('ZADD', KEYS[1], 0, '#' .. #ARGV)
            for i, member in ipairs(ARGV) do
                redis.call('ZADD', KEYS[1], i, member)
            end
            return redis.call('EXPIRE', KEYS[1], 600)
            """, Long.class);

    /**
     * 进程退出前未确认的任务仍为待处理，多实例重复发布同一版本可安全重放。
     */
    @Scheduled(fixedDelayString = "${review.blog-likes.delay-ms:1000}",
            initialDelayString = "${review.blog-likes.initial-ms:1000}")
    public void process() {
        for (Task task : outbox.pending()) {
            try {
                publish(task, likes.firstUserIds(task.blogId()));
                outbox.complete(task);
            } catch (RuntimeException failure) {
                outbox.retry(task);
                log.warn("点赞榜同步失败，笔记 {}，异常类型 {}", task.blogId(), failure.getClass().getSimpleName());
                // 连接异常时避免同一批连续等待一百次超时。
                if (failure instanceof DataAccessException) break;
            }
        }
    }

    /**
     * 只读当前版本。缓存过期或缺少成员时按明细重建，连接异常时直接返回数据库结果。
     * @param blog 笔记 ID
     * @param version 与可见性一同查出的版本
     * @return 按原点赞顺序排列的用户 ID
     */
    public List<Long> first(long blog, String version) {
        if (version.isEmpty()) return likes.firstUserIds(blog);
        Task task = new Task(blog, version);
        try {
            Set<String> members = redis.opsForZSet().range(key(task), 0, 6);
            if (members != null && !members.isEmpty() && members.size() <= 6
                    && members.iterator().next().equals("#" + (members.size() - 1))) {
                return members.stream().skip(1).map(Long::valueOf).toList();
            }
        } catch (DataAccessException failure) {
            log.debug("点赞榜缓存不可用，回源笔记 {}", blog);
            return likes.firstUserIds(blog);
        } catch (NumberFormatException malformed) {
            log.warn("点赞榜存在非法成员，重建笔记 {}", blog);
        }
        List<Long> ids = likes.firstUserIds(blog);
        try {
            publish(task, ids);
        } catch (DataAccessException failure) {
            // 回填只为后续请求加速，本次已有完整查询结果。
            log.debug("点赞榜回填失败，笔记 {}", blog);
        }
        return ids;
    }

    /**
     * 为每次有效变更隔离缓存键
     * @param task 笔记与版本
     * @return Redis 有序集合键
     */
    private String key(Task task) {
        return BLOG_LIKED_KEY + task.blogId() + ":" + task.version();
    }

    /**
     * 版本键只供相同版本的读请求使用，旧榜十分钟后自动淘汰。
     * @param task 已提交的版本
     * @param ids 按时间及明细 ID 排序的用户
     */
    private void publish(Task task, List<Long> ids) {
        redis.execute(PUBLISH, List.of(key(task)), ids.stream().map(String::valueOf).toArray());
    }
}
