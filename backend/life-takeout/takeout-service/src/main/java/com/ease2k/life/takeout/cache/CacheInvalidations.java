package com.ease2k.life.takeout.cache;

import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/**
 * 事务失效队列。任务随商品事务持久化，未确认删除的键禁止读取和回填。
 */
@Slf4j
public final class CacheInvalidations {
    // 集群通过共享代次隔离旧回填，单实例继续使用原键和进程内标记。
    private StringRedisTemplate versions;
    // 同一门店同一键最多一批正在检查、一批等待。已开始的检查不能供后来的请求复用。
    private final Map<String, CompletableFuture<String>> waiting = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Void>> running = new ConcurrentHashMap<>();
    private static final String DELETE_TASK = "DELETE FROM cache_invalidation WHERE id = ?";
    private final JdbcTemplate jdbc;
    private final CacheProtection protection;
    // 同键的多次更新独立确认，避免先完成的旧任务解除新任务的保护。
    private final Map<String, Set<String>> pending = new ConcurrentHashMap<>();
    private final Map<String, Predicate<String>> removers = new ConcurrentHashMap<>();

    /**
     * 启动时先恢复全部未完成标记，包含尚未到重试时间的任务。
     * @param jdbc 业务数据源
     * @param protection 缓存保护与指标
     * @param metrics 应用指标注册表
     */
    public CacheInvalidations(JdbcTemplate jdbc, CacheProtection protection, MeterRegistry metrics) {
        this.jdbc = jdbc;
        this.protection = protection;
        jdbc.query("SELECT id, cache_name, cache_key FROM cache_invalidation", row -> {
            mark(row.getString(2), row.getString(3), row.getString(1));
        });
        metrics.gauge("takeout.cache.pending", pending,
                map -> map.values().stream().mapToInt(Set::size).sum());
    }

    /**
     * 启用集群后以数据库任务为准，其他实例可能已经完成本机启动时恢复的任务。
     * @param redis 仅集群模式需要解析的共享缓存连接
     * @param enabled 是否使用跨实例缓存代次
     */
    @Autowired
    public void configureCluster(ObjectProvider<StringRedisTemplate> redis, @Value("${life.cluster.enabled:false}") boolean enabled) {
        if (enabled) {
            versions = redis.getObject();
            pending.clear();
        }
    }

    /**
     * 版本键过期或被淘汰后生成随机新代次，避免旧查询重新填入当前版本。
     * @param name 缓存名
     * @param key 含门店的业务键
     * @return 本次读取的物理键，失效待补偿或 Redis 不可用时返回空
     */
    public String readKey(String name, String key) {
        if (versions == null) return key;
        String pointer = "life:epoch:" + name + "::" + key;
        // 事务内查询不能共享其他连接的可见性，也不能持有连接排队等待回源。
        if (TransactionSynchronizationManager.isActualTransactionActive()) return inspect(name, key, pointer);
        var batch = new CompletableFuture<String>();
        var owner = waiting.putIfAbsent(pointer, batch);
        if (owner != null) {
            protection.count(name, "epoch_joined");
            return owner.join();
        }
        var done = new CompletableFuture<Void>();
        try {
            var previous = running.put(pointer, done);
            if (previous != null) previous.join();
            // 查 Redis 和 MySQL 前封闭本批，后到请求必须重新检查提交状态。
            waiting.remove(pointer, batch);
            String result = inspect(name, key, pointer);
            batch.complete(result);
            return result;
        } catch (RuntimeException | Error failure) {
            batch.completeExceptionally(failure);
            throw failure;
        } finally {
            waiting.remove(pointer, batch);
            running.remove(pointer, done);
            done.complete(null);
        }
    }

    /**
     * 检查共享代次及提交后尚未完成的补偿。
     * @param name 缓存名
     * @param key 含门店的业务键
     * @param pointer 共享代次键
     * @return 安全的物理键，无法确认时绕过缓存
     */
    private String inspect(String name, String key, String pointer) {
        String epoch = protection.redis(name, "epoch", () -> {
            var values = versions.opsForValue();
            String current = values.get(pointer);
            if (current != null) return current;
            String fresh = UUID.randomUUID().toString();
            return Boolean.TRUE.equals(values.setIfAbsent(pointer, fresh, Duration.ofMinutes(10)))
                    ? fresh : values.get(pointer);
        }, null);
        // 提交后若删除失败，所有节点都必须回源，不能只依赖发起修改的进程。
        if (epoch == null || Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM cache_invalidation WHERE cache_name=? AND cache_key=?)",
                Boolean.class, name, key))) return null;
        return key + ":v:" + epoch;
    }

    /**
     * 注册真实删除动作，重试时不重复创建任务。
     * @param name 缓存名
     * @param remover 返回是否成功的删除动作
     */
    public void register(String name, Predicate<String> remover) {
        removers.put(name, remover);
    }

    /**
     * 检查键是否处于待补偿状态。
     * @param name 缓存名
     * @param key 业务键
     * @return 是否需要绕开缓存
     */
    public boolean blocked(String name, Object key) {
        return pending.containsKey(name + "::" + key);
    }

    /**
     * 将任务加入对应键的待处理集合。
     * @param name 缓存名
     * @param key 业务键
     * @param id 任务编号
     */
    private void mark(String name, String key, String id) {
        if (versions != null) return;
        pending.compute(name + "::" + key, (ignored, ids) -> {
            if (ids == null) {
                ids = ConcurrentHashMap.newKeySet();
            }
            ids.add(id);
            return ids;
        });
    }

    /**
     * 仅在最后一个任务完成后解除保护。
     * @param name 缓存名
     * @param key 业务键
     * @param id 任务编号
     */
    private void unmark(String name, String key, String id) {
        pending.computeIfPresent(name + "::" + key, (ignored, ids) -> {
            ids.remove(id);
            return ids.isEmpty() ? null : ids;
        });
    }

    /**
     * 在业务事务内写任务，回滚撤销标记，提交后立即尝试删除。
     * @param name 缓存名
     * @param key 业务键
     */
    public void enqueue(String name, String key) {
        String id = UUID.randomUUID().toString();
        mark(name, key, id);
        try {
            jdbc.update("INSERT INTO cache_invalidation(id, cache_name, cache_key) VALUES (?,?,?)", id, name, key);
        } catch (RuntimeException failure) {
            unmark(name, key, id);
            throw failure;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            attempt(name, key, id);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /**
             * 事务结果确定后处理，未知结果保留保护等待数据库确认。
             * @param status 事务完成状态
             */
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_COMMITTED) {
                    attempt(name, key, id);
                } else if (status == STATUS_ROLLED_BACK) {
                    unmark(name, key, id);
                }
            }
        });
    }

    /**
     * 已提交的业务不因缓存故障返回失败。
     * @param name 缓存名
     * @param key 业务键
     * @param id 任务编号
     * @return 删除是否成功
     */
    private boolean attempt(String name, String key, String id) {
        try {
            if (removers.get(name).test(key)) {
                // 旧任务重复执行最多引起一次冷读，不会重新发布旧代次。
                if (versions != null) versions.delete("life:epoch:" + name + "::" + key);
                unmark(name, key, id);
                acknowledge(id);
                return true;
            }
        } catch (RuntimeException failure) {
            log.warn("缓存失效待重试，缓存={}，异常={}", name, failure.getClass().getSimpleName());
        }
        protection.count(name, "eviction_failed");
        return false;
    }

    /**
     * 业务已提交，确认失败只保留持久化任务供定时器重试。
     * @param id 本次完成的失效任务
     */
    private void acknowledge(String id) {
        try {
            var source = jdbc.getDataSource();
            if (source != null && TransactionSynchronizationManager.hasResource(source)) {
                // afterCompletion 时原连接尚未归还，挂起它，避免确认依赖连接池重置时的隐式提交。
                // 池已满时不能让所有提交回调持有旧连接互等，保留任务交给定时器。
                if (source instanceof HikariDataSource pool
                        && pool.getHikariPoolMXBean().getActiveConnections() >= pool.getMaximumPoolSize()) {
                    log.warn("连接池已满，缓存任务确认待重试");
                    return;
                }
                var cleanup = new TransactionTemplate(new JdbcTransactionManager(source));
                cleanup.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                cleanup.executeWithoutResult(status -> jdbc.update(DELETE_TASK, id));
            } else {
                jdbc.update(DELETE_TASK, id);
            }
        } catch (RuntimeException failure) {
            log.warn("缓存任务确认待重试，异常={}", failure.getClass().getSimpleName());
        }
    }

    /**
     * 分批清理已完成任务，失败按 1 至 64 秒指数退避。
     */
    @Scheduled(fixedDelay = 1000)
    public void retry() {
        var rows = jdbc.queryForList("SELECT id, cache_name, cache_key FROM cache_invalidation "
                + "WHERE retry_at <= NOW(3) ORDER BY retry_at, id LIMIT 100");
        for (var row : rows) {
            String id = (String) row.get("id");
            String name = (String) row.get("cache_name");
            String key = (String) row.get("cache_key");
            // 集群中其他节点没有本机标记，必须实际失效成功才能确认。
            boolean doneHere = versions == null && !pending.getOrDefault(name + "::" + key, Set.of()).contains(id);
            if (doneHere) {
                acknowledge(id);
            } else if (!attempt(name, key, id)) {
                jdbc.update("UPDATE cache_invalidation SET retry_at = TIMESTAMPADD(SECOND, "
                        + "1 << LEAST(attempts, 6), NOW(3)), attempts = attempts + 1 WHERE id = ?", id);
            }
        }
    }
}
