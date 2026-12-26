package com.ease2k.life.server;

import com.ease2k.life.server.analytics.AnalyticsRange;
import com.ease2k.life.server.exception.AnalyticsException;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.entity.Employee;
import org.junit.jupiter.api.Test;
import com.ease2k.life.server.analytics.AnalyticsCacheService;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.util.Map;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.*;

/**
 * 固定跨年时刻，避免统计窗口测试依赖机器日期。
 */
class AnalyticsTest {
    private final LocalDateTime now = LocalDateTime.parse("2026-01-02T14:30");

    /**
     * 验证同期截止时间、非法日期和金额精度。
     */
    @Test
    void ranges() {
        var week = AnalyticsRange.resolve("LAST_7_DAYS", null, null, now);
        assertThat(week.start()).isEqualTo("2025-12-27");
        assertThat(week.previous().until()).isEqualTo(now.minusDays(7));
        assertThat(AnalyticsRange.resolve("YESTERDAY", null, null, now).until()).isEqualTo("2026-01-02T00:00");
        for (String start : new String[]{"2026-01-03", "2025-10-04", "bad", null}) {
            assertThatThrownBy(() -> AnalyticsRange.resolve("CUSTOM", start, "2026-01-02", now))
                    .isInstanceOf(AnalyticsException.class);
        }
        assertThat(AnalyticsRange.percent(1, 0)).isNull();
        assertThat(AnalyticsRange.percent(1, 3)).isEqualByComparingTo("33.33");
        assertThat(AnalyticsRange.fen(new BigDecimal("0.29"))).isEqualTo(29);
    }

    /**
     * 模拟缓存断开和数据库异常，仅缓存不可用时允许返回真实结果。
     */
    @Test
    void redisDown() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new IllegalStateException());
        var cache = new AnalyticsCacheService(redis);
        assertThat(cache.get("todos", null, () -> Map.of("reports", 3))).containsEntry("reports", 3);
        assertThatThrownBy(() -> cache.get("todos", null, () -> {
            throw new org.springframework.dao.DataAccessResourceFailureException("模拟数据库故障");
        })).isInstanceOf(AnalyticsException.class);
        assertThat(cache.get("todos", null, () -> Map.of("reports", 4))).containsEntry("reports", 4);
    }

    /**
     * 店长的全部门店权限不能用于跨店分析。
     */
    @Test
    void platformOnly() {
        var employee = new Employee();
        employee.setPermissionMask(AdminPermission.OWNER_MASK);
        assertThat(AdminPermission.PLATFORM_ANALYTICS.allows(employee)).isFalse();
        employee.setPermissionMask(AdminPermission.PLATFORM_MASK);
        assertThat(AdminPermission.PLATFORM_ANALYTICS.allows(employee)).isTrue();
    }

    /**
     * 阻塞首个回源任务，确认第二个请求等待同一结果，不再次执行数据库查询。
     * @throws Exception 并发任务异常或超时
     */
    @Test
    void simultaneousMiss() throws Exception {
        var cache = new AnalyticsCacheService(mock(StringRedisTemplate.class, RETURNS_DEEP_STUBS));
        var first = new java.util.concurrent.CompletableFuture<Map<String, Object>>();
        var entered = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var owner = pool.submit(() -> cache.get("todos", null, () -> {
                entered.countDown();
                return first.orTimeout(5, java.util.concurrent.TimeUnit.SECONDS).join();
            }));
            assertThat(entered.await(3, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var waiter = new java.util.concurrent.FutureTask<>(() -> cache.get("todos", null, () -> {
                throw new AssertionError("重复回源");
            }));
            var thread = Thread.ofPlatform().start(waiter);
            try {
                org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(3))
                        .until(() -> thread.getState() == Thread.State.WAITING);
            } finally {
                first.complete(Map.of("reports", 1));
            }
            assertThat(waiter.get()).isSameAs(owner.get());
        }
    }
}
