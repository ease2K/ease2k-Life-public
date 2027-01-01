package com.ease2k.life.marketing.service.impl;

import com.ease2k.life.marketing.entity.VoucherOrder;
import com.ease2k.life.marketing.mapper.VoucherOrderMapper;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.*;
import java.util.UUID;

import static com.ease2k.life.marketing.service.impl.SeckillQueue.*;

/**
 * 秒杀订单流消费者
 */
@Slf4j
@Component
@EnableScheduling
@ConditionalOnProperty(name = "review.seckill.consumer", matchIfMissing = true)
public class SeckillConsumer {
    private final StreamOperations<String, String, String> stream;
    // 每个实例使用独立的消费者名称，多个实例共享同一消费组。
    private final Consumer consumer = Consumer.from(GROUP, UUID.randomUUID().toString());
    // 联合启动时读流阻塞时长必须小于共享 Redis 命令超时。
    @Value("${review.seckill.block-ms:1000}")
    private long blockMs = 1000;
    private final TransactionTemplate transaction;
    private final VoucherOrderMapper orders;
    private final SeckillQueue queue;
    private final RedissonClient locks;
    // 消费组已创建或已存在时才开始读取消息。
    private boolean ready;
    // 下次扫描待确认消息的时间戳，单位为毫秒。
    private long nextRecovery;
    // 读取失败后允许再次轮询的最早时间戳，单位为毫秒。
    private long retryAfter;
    // 下一批待确认消息的扫描范围，不包含上次扫描的最后一条消息。
    private Range<String> range = Range.unbounded();

    /**
     * 初始化订单流操作和订单处理依赖
     * @param redis Redis 字符串操作模板
     * @param transaction 订单落库事务模板
     * @param orders 优惠券订单数据访问接口
     * @param queue 秒杀队列及结果管理组件
     * @param locks 跨实例协调同一用户同一张券的消费
     */
    public SeckillConsumer(StringRedisTemplate redis,
                           @Qualifier("reviewTransactionTemplate") TransactionTemplate transaction,
                           VoucherOrderMapper orders, SeckillQueue queue, RedissonClient locks) {
        this.stream = redis.opsForStream();
        this.transaction = transaction;
        this.orders = orders;
        this.queue = queue;
        this.locks = locks;
    }

    /**
     * 从流的起点创建消费组，保留建组前写入的订单消息
     */
    private void ensureGroup() {
        try {
            stream.createGroup(STREAM, ReadOffset.from("0-0"), GROUP);
        } catch (RuntimeException e) {
            // 多个实例同时建组时，仅忽略消费组已存在的错误。
            if (!String.valueOf(NestedExceptionUtils.getMostSpecificCause(e).getMessage()).contains("BUSYGROUP")) {
                throw e;
            }
        }
        ready = true;
    }

    /**
     * 分批扫描待确认消息，接管空闲至少 10 秒的未确认消息
     */
    private void recover() {
        var pending = stream.pending(STREAM, GROUP, range, 50);
        for (var item : pending) {
            range = Range.rightUnbounded(Range.Bound.exclusive(item.getId().getValue()));
            Duration idle = Duration.ofSeconds(10);
            if (item.getElapsedTimeSinceLastDelivery().compareTo(idle) >= 0) {
                stream.claim(STREAM, GROUP, consumer.getName(), idle, item.getId()).forEach(this::consume);
            }
        }
        // 本批不足 50 条时，下一轮从头检查仍未确认的消息。
        if (pending.size() < 50) range = Range.unbounded();
    }

    /**
     * 定期接管超时消息并读取当前消费组的新订单
     */
    @Scheduled(fixedDelay = 20)
    public void poll() {
        // 轮询失败后等待 5 秒再尝试建组，避免持续重试。
        if (System.currentTimeMillis() < retryAfter) return;
        try {
            if (!ready) ensureGroup();
            if (System.currentTimeMillis() >= nextRecovery) {
                nextRecovery = System.currentTimeMillis() + 2000;
                recover();
            }
            // 有新订单立即返回，空闲时按配置短暂阻塞，定期回到待确认消息的接管流程。
            // Spring Data 只提供泛型可变参数接口，这里仅读取一个字符串键的流。
            @SuppressWarnings("unchecked")
            var batch = stream.read(consumer, StreamReadOptions.empty().count(50).block(Duration.ofMillis(blockMs)),
                    StreamOffset.create(STREAM, ReadOffset.lastConsumed()));
            if (batch != null) batch.forEach(this::consume);
        } catch (RuntimeException e) {
            ready = false;
            retryAfter = System.currentTimeMillis() + 5000;
            log.error("读取秒杀订单流失败", e);
        }
    }

    /**
     * 在事务中处理订单，事务完成后更新抢购结果并确认消息
     * @param message 包含用户、优惠券、订单号和受理时间的消息
     */
    void consume(MapRecord<String, String, String> message) {
        try {
            var fields = message.getValue();
            Long user = Long.valueOf(fields.get("user"));
            Long voucher = Long.valueOf(fields.get("voucher"));
            String id = fields.get("id");
            var time = LocalDateTime.ofEpochSecond(Long.parseLong(fields.get("time")), 0, ZONE);
            var order = new VoucherOrder().setId(Long.valueOf(id)).setVoucherId(voucher)
                    .setUserId(user).setCreateTime(time);
            // 只串行化同人同券的重投。抢锁失败时保留待确认消息，由接管流程重试。
            var lock = locks.getLock(lockKey(user, voucher));
            if (!lock.tryLock()) return;
            try {
                // 不指定固定租期，由看门狗续期，锁覆盖事务提交和结果确认。
                String state = persist(order);
                queue.finish(user, voucher, id, state, message.getId().getValue());
            } finally {
                // 续期中断或检查后失锁时不干扰原有消费结果与异常。
                try {
                    if (lock.isHeldByCurrentThread()) lock.unlock();
                } catch (IllegalMonitorStateException lost) {
                    log.warn("秒杀消费锁已失效");
                }
            }
        } catch (RuntimeException e) {
            log.error("处理秒杀消息 {} 异常，未确认的消息将自动重试", message.getId(), e);
        }
    }

    /**
     * 与订单表的用户和优惠券联合唯一键保持相同的互斥范围
     * @param user 用户 ID
     * @param voucher 优惠券 ID
     * @return 不同订单号重投时共用的锁键
     */
    static String lockKey(Long user, Long voucher) {
        return "review:lock:seckill:" + user + ":" + voucher;
    }

    /**
     * 先识别已购订单，再在同一事务中条件扣减库存并写入订单
     * @param order 根据受理消息构建的订单
     * @return 下单成功、重复购买、库存不足或活动无效的处理状态
     * @throws DuplicateKeyException 冲突后查不到该用户的购券记录时保留消息重试
     */
    private String persist(VoucherOrder order) {
        Long voucher = order.getVoucherId();
        String existing = purchaseState(order);
        if (existing != null) return existing;

        try {
            boolean created = transaction.execute(status -> {
                if (orders.deduct(voucher, order.getCreateTime()) == 0) return false;
                if (orders.createTrade(order.getId(), order.getUserId(), voucher, 1,
                        order.getCreateTime().toEpochSecond(ZONE)) != 1
                        || orders.audit(order.getId(), com.ease2k.life.marketing.entity.VoucherTransition.CREATE,
                        "USER", order.getUserId(), "秒杀下单") != 1) {
                    status.setRollbackOnly();
                    return false;
                }
                return true;
            });
            if (created) return "SUCCESS";
        } catch (DuplicateKeyException conflict) {
            // 唯一键冲突必须先回滚库存，再核实是否为同一用户的购券记录。
            existing = purchaseState(order);
            if (existing == null) throw conflict;
            return existing;
        }

        // 并发消费者可能刚用最后一张券完成本单，事务结束后优先核对订单。
        existing = purchaseState(order);
        if (existing != null) return existing;
        Integer stock = orders.findStock(voucher);
        return stock != null && stock <= 0 ? "SOLD_OUT" : "INVALID";
    }

    /**
     * 同号重投沿用成功结果，异号重复购买由 Redis 退回本次预扣
     * @param order 当前消费的订单
     * @return 已购状态，未查到订单时返回 null
     */
    private String purchaseState(VoucherOrder order) {
        Long id = orders.findOrderId(order.getUserId(), order.getVoucherId());
        if (id == null) return null;
        return id.equals(order.getId()) ? "SUCCESS" : "DUPLICATE";
    }
}
