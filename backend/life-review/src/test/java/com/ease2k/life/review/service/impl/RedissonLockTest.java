package com.ease2k.life.review.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 使用独立的本机 Redis 实例验证可重入锁、看门狗和跨节点联锁
 */
@Tag("redis")
@EnabledIfSystemProperty(named = "cache.test.port", matches = "[0-9]+")
class RedissonLockTest {
    // 缩短测试续期周期，业务客户端沿用 Redisson 默认配置。
    private static final long WATCHDOG_MS = 3000;
    private final List<RedissonClient> clients = new ArrayList<>();
    private final String key = "test:lock:" + UUID.randomUUID();

    /**
     * 为同一线程创建不同客户端，模拟不同应用实例竞争同一把锁
     * @param portProperty 指定本机 Redis 测试端口的系统属性
     * @return 本次测试独占的客户端
     */
    private RedissonClient client(String portProperty) {
        var config = new Config();
        config.setLockWatchdogTimeout(WATCHDOG_MS);
        config.useSingleServer().setAddress("redis://127.0.0.1:" + Integer.getInteger(portProperty))
                .setConnectionMinimumIdleSize(1).setSubscriptionConnectionMinimumIdleSize(1);
        var client = Redisson.create(config);
        clients.add(client);
        return client;
    }

    /**
     * 即使断言失败也关闭本轮创建的全部客户端
     */
    @AfterEach
    void shutdown() {
        clients.forEach(client -> client.shutdown(0, 2, TimeUnit.SECONDS));
    }

    /**
     * 同一线程重入两次，释放一层后其他客户端仍不能获得锁
     */
    @Test
    void reentrantLockRequiresMatchingUnlocks() {
        var owner = client("cache.test.port").getLock(key);
        var rival = client("cache.test.port").getLock(key);
        assertThat(owner.tryLock()).isTrue();
        try {
            assertThat(owner.tryLock()).isTrue();
            try {
                assertThat(owner.getHoldCount()).isEqualTo(2);
            } finally {
                owner.unlock();
            }
            assertThat(owner.getHoldCount()).isOne();
            assertThat(rival.tryLock()).isFalse();
        } finally {
            owner.unlock();
        }
        assertThat(rival.tryLock()).isTrue();
        rival.unlock();
    }

    /**
     * 持锁时间超过初始有效期，验证看门狗持续续期且竞争方不能进入
     * @throws InterruptedException 模拟长事务时线程被中断
     */
    @Test
    void watchdogRenewsLock() throws InterruptedException {
        var owner = client("cache.test.port").getLock(key);
        var rival = client("cache.test.port").getLock(key);
        assertThat(owner.tryLock()).isTrue();
        try {
            assertThat(owner.remainTimeToLive()).isBetween(1L, WATCHDOG_MS);
            Thread.sleep(WATCHDOG_MS + 1000);
            assertThat(owner.isHeldByCurrentThread()).isTrue();
            assertThat(rival.tryLock()).isFalse();
        } finally {
            owner.unlock();
        }
        assertThat(rival.isLocked()).isFalse();
    }

    /**
     * 第三个节点被占用时回滚前两把锁，释放竞争锁后要求三个节点全部加锁成功
     */
    @Test
    @Tag("multi-redis")
    @EnabledIfSystemProperty(named = "lock.second.port", matches = "[0-9]+")
    @EnabledIfSystemProperty(named = "lock.third.port", matches = "[0-9]+")
    void multiLockRollsBackPartialAcquisition() {
        assertThat(List.of(Integer.getInteger("cache.test.port"), Integer.getInteger("lock.second.port"),
                Integer.getInteger("lock.third.port"))).doesNotHaveDuplicates();
        var primary = client("cache.test.port");
        var first = primary.getLock(key);
        var second = client("lock.second.port").getLock(key);
        var third = client("lock.third.port").getLock(key);
        var rival = client("lock.third.port").getLock(key);
        var multi = primary.getMultiLock(first, second, third);
        assertThat(rival.tryLock()).isTrue();
        try {
            assertThat(multi.tryLock()).isFalse();
            assertThat(first.isLocked()).isFalse();
            assertThat(second.isLocked()).isFalse();
            assertThat(rival.isHeldByCurrentThread()).isTrue();
        } finally {
            rival.unlock();
        }
        assertThat(multi.tryLock()).isTrue();
        try {
            assertThat(List.of(first, second, third)).allMatch(lock -> lock.isHeldByCurrentThread());
        } finally {
            multi.unlock();
        }
        assertThat(List.of(first, second, third)).noneMatch(lock -> lock.isLocked());
    }
}
