package com.ease2k.life.server;

import com.ease2k.life.server.analytics.AnalyticsRange;
import org.apache.ibatis.session.SqlSessionFactory;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 一次性双库压测，使用实际映射和独立连接，绕过 Redis 与 MyBatis 一级缓存。
 */
final class AnalyticsLoad {
    /**
     * 对照同一批 30 天统计和热门笔记的评论请求。
     * @param review 点评会话工厂
     * @param orders 外卖会话工厂
     * @param window 统计范围
     * @throws Exception 查询失败
     */
    static void run(SqlSessionFactory review, SqlSessionFactory orders, AnalyticsRange window) throws Exception {
        var period = Map.of("r", window);
        for (String name : new String[]{"overview", "active", "content", "trades", "created", "conversion"}) {
            measure(review, "server.review.mapper.CommunityAnalyticsMapper." + name, period);
        }
        for (String name : new String[]{"applications", "reviews"}) {
            measure(orders, "server.mapper.OrderAnalyticsMapper." + name, period);
        }
        var page = Map.of("blogId", 1000001L, "parent", 0L, "hot", false, "offset", 0L, "limit", 11);
        measure(review, "review.mapper.BlogCommentsMapper.comments", page);
        measure(review, "review.mapper.BlogCommentsMapper.visibleCount", page);
    }

    /**
     * 记录实际执行计划，预热后并发读取完整结果集，统计单次连接获取及 SQL 延迟。
     * @param factory 对应业务库
     * @param name 映射名
     * @param params 映射参数
     * @throws Exception 数据读取或任务执行失败
     */
    private static void measure(SqlSessionFactory factory, String name, Map<String, ?> params) throws Exception {
        var cfg = factory.getConfiguration();
        var statement = cfg.getMappedStatement("com.ease2k.life." + name);
        var bound = statement.getBoundSql(params);
        var source = cfg.getEnvironment().getDataSource();
        try (var connection = source.getConnection();
             var sql = connection.prepareStatement("EXPLAIN ANALYZE " + bound.getSql())) {
            cfg.newParameterHandler(statement, params, bound).setParameters(sql);
            try (var rows = sql.executeQuery()) {
                assertThat(rows.next()).isTrue();
                System.out.println(name + " " + rows.getString(1));
            }
        }
        Callable<Long> query = () -> {
            long start = System.nanoTime();
            try (var session = factory.openSession()) {
                var rows = session.selectList(statement.getId(), params);
                assertThat(rows).isNotEmpty();
                if (name.endsWith(".visibleCount")) assertThat(rows).containsExactly(20000);
                if (name.endsWith(".comments")) assertThat(rows).hasSize(11);
            }
            return System.nanoTime() - start;
        };
        try (var pool = Executors.newFixedThreadPool(4)) {
            for (var warm : pool.invokeAll(java.util.Collections.nCopies(4, query))) warm.get();
            long[] samples = new long[40];
            int i = 0;
            for (var result : pool.invokeAll(java.util.Collections.nCopies(samples.length, query))) {
                samples[i++] = result.get();
            }
            Arrays.sort(samples);
            System.out.printf("LOAD %s P50=%.2fms P95=%.2fms%n", name, samples[19] / 1e6, samples[37] / 1e6);
        }
    }

    /**
     * 对整份报表采样，保留真实双库但绕开 Redis。线程分配量不代表堆峰值。
     * @param service 线上报表服务
     * @param now 北京时间
     * @throws Exception 并发任务失败或被中断
     */
    static void reports(com.ease2k.life.server.analytics.PlatformAnalyticsService service, java.time.LocalDateTime now) throws Exception {
        var memory = java.lang.management.ManagementFactory.getPlatformMXBean(com.sun.management.ThreadMXBean.class);
        assertThat(memory.isThreadAllocatedMemoryEnabled()).isTrue();
        var end = now.toLocalDate().minusDays(1);
        var json = new tools.jackson.databind.json.JsonMapper();
        for (String section : new String[]{"overview", "users", "merchants", "takeout", "vouchers", "content"}) {
            int days = section.equals("users") ? 90 : 30;
            var range = AnalyticsRange.resolve("CUSTOM", end.minusDays(days - 1L).toString(), end.toString(), now);
            var expected = service.report(section, range);
            expected.remove("generatedAt");
            // 输出模拟数据的所有统计值，跨提交比较时仅排除生成时间。
            System.out.println("REPORT " + section + " " + json.writeValueAsString(expected));
            long[] elapsed = new long[20];
            long allocated = 0;
            for (int i = -3; i < elapsed.length; i++) {
                long before = memory.getCurrentThreadAllocatedBytes();
                long start = System.nanoTime();
                var result = service.report(section, range);
                if (i >= 0) {
                    elapsed[i] = System.nanoTime() - start;
                    allocated += memory.getCurrentThreadAllocatedBytes() - before;
                }
                result.remove("generatedAt");
                assertThat(result).isEqualTo(expected);
            }
            Arrays.sort(elapsed);
            System.out.printf("BENCH %s P50=%.2fms P95=%.2fms allocated=%.2fMiB%n",
                    section, elapsed[9] / 1e6, elapsed[18] / 1e6, allocated / 1048576.0 / elapsed.length);
            // 同时回源时，各线程的买家集合与趋势必须互不污染。仅压测本轮两条重点路径。
            if (section.equals("overview") || section.equals("users")) {
                Callable<Long> read = () -> {
                    long start = System.nanoTime();
                    var result = service.report(section, range);
                    long duration = System.nanoTime() - start;
                    result.remove("generatedAt");
                    assertThat(result).isEqualTo(expected);
                    return duration;
                };
                try (var pool = Executors.newFixedThreadPool(4)) {
                    for (var warm : pool.invokeAll(java.util.Collections.nCopies(4, read))) warm.get();
                    long[] concurrent = new long[40];
                    int index = 0;
                    for (var sample : pool.invokeAll(java.util.Collections.nCopies(concurrent.length, read))) {
                        concurrent[index++] = sample.get();
                    }
                    Arrays.sort(concurrent);
                    System.out.printf("CONCURRENT %s P50=%.2fms P95=%.2fms%n",
                            section, concurrent[19] / 1e6, concurrent[37] / 1e6);
                }
            }
        }
    }

    /**
     * 四个独立缓存服务共享一个临时 Redis，同步制造跨实例冷启动和热读。
     * @param service 统计服务
     * @param redis 隔离缓存
     * @param now 北京时间
     * @throws Exception 报表、屏障或并发任务异常
     */
    static void cache(com.ease2k.life.server.analytics.PlatformAnalyticsService service,
                      org.springframework.data.redis.core.StringRedisTemplate redis, java.time.LocalDateTime now)
            throws Exception {
        var end = now.toLocalDate().minusDays(1);
        var json = new tools.jackson.databind.json.JsonMapper();
        var nodes = java.util.stream.IntStream.range(0, 4)
                .mapToObj(i -> new com.ease2k.life.server.analytics.AnalyticsCacheService(redis)).toList();
        try (var pool = Executors.newFixedThreadPool(4)) {
            for (String section : java.util.List.of("overview", "users")) {
                int days = section.equals("users") ? 90 : 30;
                var r = AnalyticsRange.resolve("CUSTOM", end.minusDays(days - 1L).toString(), end.toString(), now);
                var reference = service.report(section, r);
                reference.remove("generatedAt");
                var expected = json.readTree(json.writeValueAsString(reference));
                for (boolean cold : new boolean[]{true, false}) {
                    var calls = new java.util.concurrent.atomic.AtomicInteger();
                    long[] times = new long[40];
                    for (int batch = 0; batch < 10; batch++) {
                        String name = "bench:" + section + ":" + (cold ? batch : 9);
                        var gate = new java.util.concurrent.CyclicBarrier(4);
                        var tasks = nodes.stream().<Callable<Long>>map(node -> () -> {
                            gate.await(10, java.util.concurrent.TimeUnit.SECONDS);
                            long start = System.nanoTime();
                            var result = node.get(name, r, () -> {
                                calls.incrementAndGet();
                                return service.report(section, r);
                            });
                            long elapsed = System.nanoTime() - start;
                            var copy = new java.util.LinkedHashMap<>(result);
                            copy.remove("generatedAt");
                            assertThat(json.readTree(json.writeValueAsString(copy))).isEqualTo(expected);
                            return elapsed;
                        }).toList();
                        int i = 4 * batch;
                        for (var future : pool.invokeAll(tasks)) times[i++] = future.get();
                    }
                    Arrays.sort(times);
                    System.out.printf("CACHE %s cold=%s queries=%d P50=%.2fms P95=%.2fms%n",
                            section, cold, calls.get(), times[19] / 1e6, times[37] / 1e6);
                    assertThat(calls.get()).isEqualTo(cold ? 10 : 0);
                }
            }
        }
    }
}
