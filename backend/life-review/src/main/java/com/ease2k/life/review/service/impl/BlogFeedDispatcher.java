package com.ease2k.life.review.service.impl;

import com.ease2k.life.review.mapper.BlogFeedOutboxMapper;
import com.ease2k.life.review.service.impl.BlogFeedWriter.Delivery;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 分批投递已提交的关注动态，Redis 网络调用期间不持有审核事务和数据库连接。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BlogFeedDispatcher {
    // 每轮最多处理 5120 条，避免积压时长时间占用调度线程。
    private static final int MAX_BATCHES = 20;
    private final BlogFeedOutboxMapper outbox;
    private final BlogFeedWriter writer;

    /**
     * 允许多实例重复读取同一批次，固定成员与分数保证重放幂等。
     * Redis 成功后若确认失败，下一轮仍能重放未删除的任务。
     */
    @Scheduled(fixedDelayString = "${review.feed.delay-ms:1000}", initialDelayString = "${review.feed.initial-ms:1000}")
    public void process() {
        for (int i = 0; i < MAX_BATCHES; i++) {
            var batch = outbox.pending();
            if (batch.isEmpty()) return;
            try {
                writer.deliver(batch.stream().map(task ->
                        new Delivery(task.blogId(), task.fanId(), task.score())).toList());
            } catch (RuntimeException failure) {
                // 流水线可能只写入部分收件箱，保留整批，避免断连时连续超时。
                outbox.retry(batch);
                log.warn("关注动态投递失败，保留 {} 条任务，异常类型 {}", batch.size(), failure.getClass().getSimpleName());
                return;
            }
            outbox.complete(batch);
        }
    }
}
