package com.ease2k.life.server;

import com.zaxxer.hikari.HikariDataSource;
import java.lang.management.ManagementFactory;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.stream.IntStream;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 仅由隔离压测显式导入，按客户端序号关联同一请求的耗时，不采集 SQL 参数或令牌。
 */
@Aspect
@ConditionalOnProperty(name = "life.test.diagnose", havingValue = "true")
class LoadDiagnostics {
    // 客户端线程仅在一次同步 HTTP 调用期间持有样本序号。
    static final ThreadLocal<Integer> SAMPLE = new ThreadLocal<>();
    private final HikariDataSource pool;
    // 各批次串行执行，服务端线程只写当前请求独占的数组位置。
    private volatile Batch current;

    /**
     * 只观察外卖连接池。
     * @param pool 单体外卖数据源
     */
    LoadDiagnostics(@Qualifier("takeoutDataSource") HikariDataSource pool) {
        this.pool = pool;
        // 使用池自身的计时回调，仅记录借连接耗时，不包含初始化门店变量和执行 SQL。
        pool.setMetricsTrackerFactory((name, stats) -> new com.zaxxer.hikari.metrics.IMetricsTracker() {
            /**
             * 把同一请求多次借连接的耗时累加到对应样本。
             * @param elapsedAcquiredNanos 连接池报告的纳秒耗时
             */
            @Override
            public void recordConnectionAcquiredNanos(long elapsedAcquiredNanos) {
                capture("acquire", elapsedAcquiredNanos);
            }
        });
    }

    /**
     * 记录各段墙钟时间。控制器耗时包含其内部的 Mapper 调用，不可相加。
     * @param call 原始业务调用
     * @return 未修改的结果
     * @throws Throwable 原样传播业务和系统异常
     */
    @Around("execution(* com.ease2k.life.merchant.MerchantCatalogService.enabled(..)) || "
            + "execution(* com.ease2k.life.merchant.MerchantCatalogService.menuStock(..)) || "
            + "execution(* com.ease2k.life.server.MerchantOrderStock.check(..)) || "
            + "execution(* com.ease2k.life.server.MerchantMenu.beforeBodyWrite(..)) || "
            + "execution(* com.ease2k.life.takeout.service.MenuService.menu(..)) || "
            + "execution(* com.ease2k.life.takeout.service.MenuSalesService.getLast30Days(..)) || "
            + "execution(* com.ease2k.life.takeout.controller.user.OrderController.submmit(..)) || "
            + "execution(* com.ease2k.life.takeout.mapper.OrderMapper.lockMerchant(..)) || "
            + "execution(* com.ease2k.life.takeout.mapper.ShoppingCartMapper.listByUserIdForUpdate(..)) || "
            + "execution(* com.ease2k.life.takeout.mapper.OrderDetailMapper.insertBatch(..))")
    public Object measure(ProceedingJoinPoint call) throws Throwable {
        String stage = call.getSignature().getName();
        Batch batch = current;
        boolean detail = batch != null && stage.equals("insertBatch");
        if (detail) batch.writers.add(Thread.currentThread());
        boolean sales = batch != null && batch.name.equals("hot") && stage.equals("getLast30Days");
        long start = System.nanoTime();
        if (sales) batch.sales.put(Thread.currentThread(), start);
        try {
            return call.proceed();
        } finally {
            if (sales) batch.sales.remove(Thread.currentThread());
            if (detail) batch.writers.remove(Thread.currentThread());
            capture(stage, System.nanoTime() - start);
        }
    }

    /**
     * 每个 HTTP 请求对应独立槽位，未标记的准备和清理操作不参与统计。
     * @param stage 计时阶段
     * @param nanos 本次耗时
     */
    private void capture(String stage, long nanos) {
        Batch batch = current;
        if (batch == null || !(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs)) return;
        String id = attrs.getRequest().getHeader("X-Life-Sample");
        if (id == null) return;
        int slot = Integer.parseInt(id);
        batch.stages.computeIfAbsent(stage, k -> new AtomicLongArray(batch.times.length)).addAndGet(slot, nanos);
    }

    /**
     * 在客户端起跑前启动独立采样连接。
     * @param name 场景
     * @param times 未排序的客户端纳秒耗时
     * @return 本批次采样器
     * @throws SQLException 无法读取临时实例状态
     */
    Batch start(String name, long[] times) throws SQLException {
        current = new Batch(name, times);
        return current;
    }

    /**
     * 以批次前后差值统计 InnoDB 行锁等待，短间隔快照仅用于归属定位。
     */
    final class Batch implements AutoCloseable {
        private final String name;
        private final long[] times;
        private final Map<String, AtomicLongArray> stages = new ConcurrentHashMap<>();
        // 只采样超过 8 毫秒的销量读取，避免每个请求都抓取堆栈。
        private final Map<Thread, Long> sales = new ConcurrentHashMap<>();
        private final java.util.Set<Thread> writers = ConcurrentHashMap.newKeySet();
        private final Map<String, Integer> frames = new TreeMap<>();
        private final Map<String, Integer> locks = new TreeMap<>();
        private final java.sql.Connection monitor;
        private final long[] before;
        private final java.util.concurrent.ExecutorService sampler = Executors.newSingleThreadExecutor();
        private final java.util.concurrent.Future<?> job;
        private volatile boolean stop;
        private int peak;
        private int ticks;
        private int queued;

        /**
         * 使用专用连接避免采样占用待测连接池。
         * @param name 批次名称
         * @param times 原始请求耗时
         * @throws SQLException 连接或计数查询失败
         */
        Batch(String name, long[] times) throws SQLException {
            this.name = name;
            this.times = times;
            monitor = DriverManager.getConnection("jdbc:mysql://127.0.0.1:" + Integer.getInteger("life.test.mysql")
                    + "/p3_test?connectTimeout=3000&socketTimeout=3000", "root", "");
            try {
                before = counters();
            } catch (SQLException failure) {
                monitor.close();
                throw failure;
            }
            job = sampler.submit(() -> {
                try (var sql = monitor.createStatement()) {
                    while (!stop) {
                        int pending = pool.getHikariPoolMXBean().getThreadsAwaitingConnection();
                        peak = Math.max(peak, pending);
                        ticks++;
                        if (pending > 0) queued++;
                        if (name.contains("order") || name.equals("same-cart")) {
                            // 同一等待者可能被多个事务阻塞，只按请求锁去重。
                            try (var rows = sql.executeQuery("""
                                    SELECT DISTINCT l.ENGINE_LOCK_ID,l.OBJECT_NAME,l.INDEX_NAME,l.LOCK_MODE
                                    FROM performance_schema.data_lock_waits w JOIN performance_schema.data_locks l
                                      ON l.ENGINE=w.ENGINE AND l.ENGINE_LOCK_ID=w.REQUESTING_ENGINE_LOCK_ID
                                    WHERE l.OBJECT_SCHEMA='p3_test'
                                    """)) {
                                while (rows.next()) {
                                    locks.merge(rows.getString(2) + "/" + rows.getString(3) + "/" + rows.getString(4),
                                            1, Integer::sum);
                                }
                            }
                        }
                        if (!sales.isEmpty()) sampleSales();
                        // 只对仍在写明细的线程采样，保留方法名，不输出 SQL 或用户数据。
                        if (ticks % 5 == 0 && !writers.isEmpty()) {
                            for (var writer : writers) {
                                var stack = writer.getStackTrace();
                                if (stack.length == 0) continue;
                                var frame = Arrays.stream(stack).filter(f -> f.getClassName().contains("Translator")
                                        || f.getClassName().contains("ErrorCodesFactory")).findFirst().orElse(stack[0]);
                                frames.merge(frame.getClassName() + "." + frame.getMethodName(), 1, Integer::sum);
                            }
                        }
                        Thread.sleep(2);
                    }
                }
                return null;
            });
        }

        /**
         * 区分等待同键任务、访问 Redis 和其他销量处理。同一线程可被多次采到。
         */
        private void sampleSales() {
            long now = System.nanoTime();
            sales.forEach((thread, start) -> {
                if (now - start < TimeUnit.MILLISECONDS.toNanos(8)) return;
                var stack = thread.getStackTrace();
                if (!start.equals(sales.get(thread))) return;
                boolean joined = Arrays.stream(stack).anyMatch(frame ->
                        frame.getClassName().equals("java.util.concurrent.FutureTask")
                                && frame.getMethodName().equals("awaitDone"));
                boolean redis = Arrays.stream(stack).anyMatch(frame ->
                        frame.getClassName().startsWith("org.springframework.data.redis."));
                frames.merge(joined ? "joined" : redis ? "redis" : "other", 1, Integer::sum);
            });
        }

        /**
         * 读取等待次数、累计等待毫秒、死锁数和 JVM 垃圾收集毫秒。
         * @return 当前累计计数
         * @throws SQLException 查询失败
         */
        private long[] counters() throws SQLException {
            try (var sql = monitor.createStatement();
                 var rows = sql.executeQuery("""
                         SELECT VARIABLE_NAME, VARIABLE_VALUE FROM performance_schema.global_status
                         WHERE VARIABLE_NAME IN ('Innodb_row_lock_waits','Innodb_row_lock_time')
                         UNION ALL
                         SELECT NAME,CAST(COUNT AS CHAR) FROM information_schema.innodb_metrics
                         WHERE NAME='lock_deadlocks' AND STATUS='enabled'
                         """)) {
                var values = new TreeMap<String, Long>(String.CASE_INSENSITIVE_ORDER);
                while (rows.next()) values.put(rows.getString(1), rows.getLong(2));
                if (values.size() != 3) throw new SQLException("临时实例缺少锁指标，已读取 " + values.keySet());
                return new long[]{values.get("Innodb_row_lock_waits"), values.get("Innodb_row_lock_time"),
                        values.get("lock_deadlocks"), ManagementFactory.getGarbageCollectorMXBeans().stream()
                        .mapToLong(bean -> bean.getCollectionTime()).sum()};
            }
        }

        /**
         * 选取端到端最慢的 1% 请求，按同一批序号计算各段均值。
         * @throws Exception 采样线程或统计查询失败
         */
        void report() throws Exception {
            stop = true;
            job.get(5, TimeUnit.SECONDS);
            long[] after = counters();
            var slow = IntStream.range(0, times.length).boxed()
                    .sorted(Comparator.comparingLong(i -> -times[i])).limit((times.length + 99) / 100).toList();
            stages.put("total", new AtomicLongArray(times));
            var tail = new TreeMap<String, Long>();
            stages.forEach((key, data) -> tail.put(key,
                    Math.round(slow.stream().mapToLong(data::get).average().orElseThrow() / 1000)));
            if (name.contains("order")) {
                var max = new TreeMap<String, Long>();
                stages.forEach((key, data) -> max.put(key, IntStream.range(0, times.length).mapToLong(data::get).max().orElseThrow() / 1000));
                System.out.println("TRACE maxUs " + max);
            }
            if (!frames.isEmpty()) System.out.println("TRACE " + name + " stacks=" + frames);
            System.out.printf("TRACE %s pool=%d peak=%d queued=%d/%d waits=%d waitMs=%d deadlocks=%d gcMs=%d locks=%s slowUs=%s%n",
                    name, pool.getMaximumPoolSize(), peak, queued, ticks, after[0] - before[0], after[1] - before[1],
                    after[2] - before[2], after[3] - before[3], locks, tail);
        }

        /**
         * 请求或采样失败时也关闭独立资源。
         * @throws SQLException 关闭监测连接失败
         */
        @Override
        public void close() throws SQLException {
            current = null;
            stop = true;
            sampler.shutdownNow();
            monitor.close();
        }
    }
}
