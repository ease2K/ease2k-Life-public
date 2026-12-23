package com.ease2k.life.takeout.messaging;

import com.ease2k.life.takeout.message.MessageEnvelope;
import com.ease2k.life.takeout.message.OutboxMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.SmartLifecycle;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * 逐个目标领取、校验和投递发件箱记录。
 */
@Slf4j
class OutboxDispatcher implements SmartLifecycle {
    private static final int SENT = 2, RETRY = 3, FAILED = 4;
    private static final int[] BACKOFF = {5, 15, 30, 60, 300};
    private final List<MessagePublisher> publishers;
    private final MessagingProperties.Outbox config;
    private final OutboxMapper mapper;
    private final TransactionTemplate transaction;
    private final JsonMapper json;
    private final OrderRouting routing;
    private final List<ScheduledExecutorService> workers = new ArrayList<>();

    /**
     * 领取事务使用读已提交隔离级别。
     * @param publishers 已启用的发布器
     * @param settings 消息配置
     * @param mapper 发件箱映射
     * @param manager 外卖事务管理器
     * @param json 消息编解码器
     * @param routing 当前应用的消息路由
     */
    OutboxDispatcher(List<MessagePublisher> publishers, MessagingProperties settings, OutboxMapper mapper,
                     PlatformTransactionManager manager, JsonMapper json, OrderRouting routing) {
        this.publishers = publishers;
        this.config = settings.outbox();
        this.mapper = mapper;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setIsolationLevel(TransactionTemplate.ISOLATION_READ_COMMITTED);
        this.json = json;
        this.routing = routing;
    }

    /**
     * 每个目标一个周期任务，固定延迟避免网络故障时堆积后续轮询。
     */
    @Override
    public synchronized void start() {
        if (isRunning() || publishers.isEmpty()) return;
        for (MessagePublisher publisher : publishers) {
            var worker = Executors.newSingleThreadScheduledExecutor(
                    Thread.ofPlatform().name("outbox-" + publisher.type()).factory());
            workers.add(worker);
            worker.scheduleWithFixedDelay(() -> {
                try {
                    dispatch(publisher);
                } catch (RuntimeException ex) {
                    log.error("消息轮询异常，目标 {}，类型 {}", publisher.type(), ex.getClass().getSimpleName());
                }
            }, 0, config.pollInterval(), TimeUnit.MILLISECONDS);
        }
    }

    /**
     * 中断未完成的发送，由下次轮询回收租约。
     */
    @Override
    public synchronized void stop() {
        workers.forEach(ScheduledExecutorService::shutdownNow);
        workers.clear();
    }

    @Override
    public synchronized boolean isRunning() {
        return !workers.isEmpty();
    }

    /**
     * 每次只领取一条，避免等待网络确认时租约过期。
     * @param publisher 当前目标的发布器
     */
    void dispatch(MessagePublisher publisher) {
        for (int i = 0; i < config.batchSize() && !Thread.currentThread().isInterrupted(); i++) {
            OutboxMessage row = transaction.execute(tx -> {
                OutboxMessage next = mapper.lockNext(publisher.type());
                if (next == null) return null;
                if (next.getClaimToken() != null) {
                    failure(next, "LEASE_EXPIRED");
                    next.setClaimToken(null);
                    return next;
                }
                next.setClaimToken(UUID.randomUUID().toString());
                mapper.claim(next, config.leaseSeconds());
                return next;
            });
            if (row == null) break;
            if (row.getClaimToken() == null) continue;
            try {
                var message = json.readValue(row.getPayload(), MessageEnvelope.class);
                if (message == null || !row.getMessageId().equals(message.messageId())) {
                    throw new IllegalArgumentException("消息编号不一致");
                }
                routing.checkDestination(row, message);
                // MySQL JSON 读回时会补空格，重新紧凑编码以保持收发大小限制一致。
                row.setPayload(json.writeValueAsString(message));
            } catch (RuntimeException malformed) {
                mapper.finish(row, FAILED, 0, "INVALID_MESSAGE");
                continue;
            }
            try {
                publisher.publish(row);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception ex) {
                failure(row, ex.getClass().getSimpleName());
                continue;
            }
            mapper.finish(row, SENT, 0, null);
        }
    }

    /**
     * 不保存异常正文，避免连接参数和消息内容进入数据库或日志。
     */
    private void failure(OutboxMessage row, String reason) {
        boolean exhausted = row.getRetryCount() >= config.maxRetries();
        int base = BACKOFF[Math.min(row.getRetryCount(), BACKOFF.length - 1)];
        int delay = base + ThreadLocalRandom.current().nextInt(1 + base / 5);
        mapper.finish(row, exhausted ? FAILED : RETRY, delay, reason);
        if (exhausted) log.error("消息重试耗尽，记录 {}，原因 {}", row.getId(), reason);
    }
}
