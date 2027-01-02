package com.ease2k.life.server;

import com.ease2k.life.server.analytics.AnalyticsRange;
import com.ease2k.life.server.analytics.PlatformAnalyticsService;
import com.ease2k.life.server.mapper.OrderAnalyticsMapper;
import com.ease2k.life.server.mapper.OrderAnalyticsMapper.Buyer;
import com.ease2k.life.server.review.mapper.CommunityAnalyticsMapper;
import org.apache.ibatis.executor.result.DefaultResultContext;
import org.apache.ibatis.session.ResultHandler;
import com.ease2k.life.server.exception.AnalyticsException;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.entity.Employee;
import org.junit.jupiter.api.Test;
import com.ease2k.life.server.analytics.AnalyticsCacheService;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.util.Map;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.connection.stream.StreamOffset;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.*;

/**
 * 固定跨年时刻，避免统计窗口测试依赖机器日期。
 */
class AnalyticsTest {
    /**
     * 模拟两个有序券买家与外卖交叉，核对大编号、独立身份、访客和空同期。
     */
    @Test
    @SuppressWarnings("unchecked")
    void distinctBuyers() {
        var range = AnalyticsRange.resolve("TODAY", null, null, now);
        var orders = mock(OrderAnalyticsMapper.class);
        var community = mock(CommunityAnalyticsMapper.class);
        when(community.userCounts(range)).thenReturn(new java.util.HashMap<>(Map.of("initial", 0L)));
        doAnswer(call -> {
            ResultHandler<Long> handler = call.getArgument(1);
            var context = new DefaultResultContext<Long>();
            for (long id : new long[]{7, Long.MAX_VALUE}) {
                context.nextResultObject(id);
                handler.handleResult(context);
            }
            return null;
        }).when(community).buyers(eq(range), any());
        doAnswer(call -> {
            ResultHandler<Buyer> handler = call.getArgument(1);
            var context = new DefaultResultContext<Buyer>();
            for (var buyer : java.util.List.of(new Buyer(Long.MAX_VALUE, 0), new Buyer(9L, 0),
                    new Buyer(null, 0), new Buyer(null, 3))) {
                context.nextResultObject(buyer);
                handler.handleResult(context);
            }
            return null;
        }).when(orders).buyers(eq(range), any());
        var report = new PlatformAnalyticsService(orders, community).report("users", range);
        assertThat((Map<String, Long>) report.get("metrics")).containsEntry("buyers", 4L).containsEntry("guests", 3L);
        assertThat((Map<String, Long>) report.get("previous")).containsEntry("buyers", 0L).containsEntry("guests", 0L);
    }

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
     * 跨实例等待两次后读到结果，短阻塞不能触发数据库回源。
     */
    @Test
    void waitsForLease() {
        var redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock();
        StreamOperations<String, Object, Object> stream = mock();
        when(redis.opsForValue()).thenReturn(values);
        when(redis.opsForStream()).thenReturn(stream);
        when(values.get(anyString())).thenReturn("loading:a", "loading:a", "{\"reports\":3}");
        var result = new AnalyticsCacheService(redis).get("todos", null, () -> fail("不应回源"));
        assertThat(result).containsEntry("reports", 3);
        verify(stream, times(2)).read(argThat((StreamReadOptions options) ->
                options.getBlock() > 0 && options.getBlock() <= 200), any(StreamOffset.class));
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
        var cache = new AnalyticsCacheService(mock(StringRedisTemplate.class));
        var first = new java.util.concurrent.CompletableFuture<Map<String, Object>>();
        var entered = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var owner = pool.submit(() -> cache.get("todos", null, () -> {
                entered.countDown();
                return first.orTimeout(5, java.util.concurrent.TimeUnit.SECONDS).join();
            }));
            assertThat(entered.await(3, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            // 先让一个等待者中断，后续正常请求仍须复用首个查询。
            var canceled = pool.submit(() -> {
                Thread.currentThread().interrupt();
                assertThatThrownBy(() -> cache.get("todos", null, Map::of)).isInstanceOf(AnalyticsException.class);
                return Thread.currentThread().isInterrupted();
            });
            assertThat(canceled.get(2, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var waiter = new java.util.concurrent.FutureTask<>(() -> cache.get("todos", null, () -> {
                throw new AssertionError("重复回源");
            }));
            var thread = Thread.ofPlatform().start(waiter);
            try {
                org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(3))
                        .until(() -> thread.getState() == Thread.State.TIMED_WAITING);
            } finally {
                first.complete(Map.of("reports", 1));
            }
            assertThat(waiter.get()).isSameAs(owner.get());
        }
    }

    /**
     * 不同周期的用户查询占满独立额度，概览仍可回源，退出后额度恢复。
     */
    @Test
    void separateBudgets() {
        var redis = mock(StringRedisTemplate.class);
        when(redis.opsForValue()).thenThrow(new IllegalStateException());
        var cache = new AnalyticsCacheService(redis);
        var today = AnalyticsRange.resolve("TODAY", null, null, now);
        var yesterday = today.previous();
        var earlier = yesterday.previous();
        // 嵌套不同键持有两个许可，无需依赖线程调度或延时。
        var result = cache.get("users", today, () -> cache.get("users", yesterday, () -> {
            assertThatThrownBy(() -> cache.get("users", earlier, Map::of)).isInstanceOf(AnalyticsException.class);
            return cache.get("overview", today, () -> Map.of("ok", 1));
        }));
        assertThat(result).containsEntry("ok", 1);
        assertThat(cache.get("users", earlier, () -> Map.of("ok", 2))).containsEntry("ok", 2);
    }
}
