package com.ease2k.life.merchant.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.exception.ShopException;
import com.ease2k.life.merchant.mapper.ShopMapper;
import com.ease2k.life.merchant.service.ShopGeoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
import org.redisson.api.RLock;
import java.util.concurrent.TimeUnit;
import org.redisson.client.RedisException;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands.DistanceUnit;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoLocation;
import org.springframework.data.redis.connection.RedisGeoCommands.GeoSearchCommandArgs;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.domain.geo.GeoReference;
import org.springframework.stereotype.Service;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.*;

import static com.ease2k.life.merchant.constant.ShopMessageConstant.*;

/**
 * 全量构建和增量同步共用 Redisson 写锁，普通查询只读已发布的索引
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ShopGeoServiceImpl implements ShopGeoService {
    private final ShopMapper shops;
    private final StringRedisTemplate redis;
    private final RedissonClient locks;
    // 先写入新版本，再切换入口。旧版本保留至在途请求完成后自动过期。
    private static final String ACTIVE = SHOP_GEO_KEY + "active";
    private static final Duration LIFETIME = Duration.ofHours(12);
    private static final int BATCH_SIZE = 500;
    // 清单独立于 GEO 键，区分从未有过商铺的范围与丢失的索引。只撤销本次读取的版本。
    private static final RedisScript<Long> CHECK = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            local expected = redis.call('HGET', KEYS[2], KEYS[3]) or '0'
            if ARGV[2] == 'bad' or redis.call('HEXISTS', KEYS[2], 'ready') == 0
                or tonumber(expected) ~= redis.call('ZCARD', KEYS[3]) then
                redis.call('DEL', KEYS[1])
                return 0
            end
            return 1
            """, Long.class);

    // 增量只按实际增删数修改清单，不能用已缺损的索引大小覆盖预期值。
    private static final RedisScript<Long> UPDATE = RedisScript.of("""
            if redis.call('HEXISTS', KEYS[1], 'ready') == 0 then return 0 end
            local delta
            if #ARGV == 1 then
                delta = -redis.call('ZREM', KEYS[2], ARGV[1])
            else
                delta = redis.call('GEOADD', KEYS[2], ARGV[2], ARGV[3], ARGV[1])
                redis.call('EXPIRE', KEYS[2], ARGV[4])
            end
            if delta ~= 0 then redis.call('HINCRBY', KEYS[1], KEYS[2], delta) end
            return 1
            """, Long.class);

    /**
     * 默认首次查询时导入，显式开启时启动即重建
     * @param event 应用就绪事件
     */
    @EventListener
    public void initialize(ApplicationReadyEvent event) {
        if (event.getApplicationContext().getEnvironment().getProperty("review.geo.rebuild", Boolean.class, false)) {
            rebuild();
        }
    }

    /**
     * 校验 Redis GEO 支持的坐标范围
     * @param x 经度
     * @param y 纬度
     * @return 坐标是否可用
     */
    private boolean valid(Double x, Double y) {
        return x != null && y != null && Math.abs(x) <= 180 && Math.abs(y) <= 85.05112878;
    }

    /**
     * 排除未定位的店铺，查询者的坐标仍沿用原范围校验。
     * @param shop 待索引或回表的商铺
     * @return 是否已提供可用位置
     */
    private boolean located(Shop shop) {
        return valid(shop.getX(), shop.getY()) && (shop.getX() != 0 || shop.getY() != 0);
    }

    /**
     * 城市为空时使用跨城市索引，分类零表示全部
     * @param version 索引版本
     * @param city 城市
     * @param type 分类 ID
     * @return Redis 键
     */
    private String key(String version, String city, long type) {
        return SHOP_GEO_KEY + version + ":" + (city == null ? "" : city) + ":" + type;
    }

    /**
     * 未标注城市的商铺只进入跨城市索引
     * @param version 索引版本
     * @param shop 商铺
     * @return 商铺所属的索引
     */
    private Set<String> keys(String version, Shop shop) {
        Set<String> result = new HashSet<>();
        if (shop == null || shop.getTypeId() == null) return result;
        for (long type : new long[]{0, shop.getTypeId()}) {
            result.add(key(version, null, type));
            if (shop.getCity() != null) result.add(key(version, shop.getCity(), type));
        }
        return result;
    }

    /**
     * 按索引合并本批写入，异常中断时临时版本也能自动回收
     * @param version 索引版本
     * @param batch 本批商铺
     * @param counts 按数据库记录累计的预期成员数
     */
    private void add(String version, List<Shop> batch, Map<String, Integer> counts) {
        Map<String, Map<String, Point>> groups = new HashMap<>();
        for (Shop shop : batch) {
            if (!located(shop)) continue;
            for (String key : keys(version, shop)) {
                groups.computeIfAbsent(key, ignored -> new HashMap<>())
                        .put(shop.getId().toString(), new Point(shop.getX(), shop.getY()));
            }
        }
        groups.forEach((key, points) -> {
            counts.merge(key, points.size(), Integer::sum);
            redis.opsForGeo().add(key, points);
            redis.expire(key, LIFETIME.plusHours(1));
        });
    }

    /**
     * 分批重建全部城市和分类的索引
     */
    @Override
    public void rebuild() {
        if (version(true) == null) log.warn("未取得地理索引写锁，跳过本次重建");
    }

    /**
     * 加锁后再次检查，避免多个实例在冷启动时重复导入
     * @param force 是否强制重建
     * @return 可供读取的完整版本，等待超时、中断或失锁时为空
     */
    private String version(boolean force) {
        String active = redis.opsForValue().get(ACTIVE);
        if (!force && active != null) return active;
        var lock = locks.getLock(SHOP_GEO_KEY + "writer");
        try {
            if (!lock.tryLock(2, TimeUnit.SECONDS)) return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return null;
        }
        try {
            active = redis.opsForValue().get(ACTIVE);
            if (!force && active != null) return active;
            String next = UUID.randomUUID().toString();
            Map<String, Integer> counts = new HashMap<>();
            long cursor = 0;
            while (true) {
                var batch = shops.selectList(Wrappers.<Shop>lambdaQuery()
                        .select(Shop::getId, Shop::getTypeId, Shop::getCity, Shop::getX, Shop::getY)
                        .gt(Shop::getId, cursor).orderByAsc(Shop::getId).last("LIMIT " + BATCH_SIZE));
                add(next, batch, counts);
                if (batch.size() < BATCH_SIZE) break;
                cursor = batch.getLast().getId();
            }
            Map<String, String> manifest = new HashMap<>();
            counts.forEach((index, size) -> manifest.put(index, size.toString()));
            manifest.put("ready", "1");
            redis.opsForHash().putAll(SHOP_GEO_KEY + next, manifest);
            redis.expire(SHOP_GEO_KEY + next, LIFETIME.plusHours(1));
            // 构建期间若失锁，不再覆盖新持有者发布的版本。
            if (!lock.isHeldByCurrentThread()) return null;
            redis.opsForValue().set(ACTIVE, next, LIFETIME);
            return next;
        } finally {
            release(lock);
        }
    }

    /**
     * 续期中断时不释放他人锁，检查后失锁也不影响查询结果。
     * @param lock 本次写锁
     */
    private void release(RLock lock) {
        try {
            if (lock.isHeldByCurrentThread()) lock.unlock();
        } catch (IllegalMonitorStateException lost) {
            log.warn("地理索引写锁已失效");
        }
    }

    /**
     * 原归属与业务写入同事务持久化，回滚不投递，实例退出后可由其他节点接手。
     * @param before 原商铺，新增时为空
     * @param id 商铺 ID
     */
    @Override
    public void changed(Shop before, long id) {
        String original = before == null ? "0:" : before.getTypeId() + ":" + Objects.toString(before.getCity(), "");
        shops.enqueueGeo(id + ":" + original);
    }

    /**
     * 定时重试无人访问的变更，读取路径也会主动处理已提交任务。
     */
    @Scheduled(fixedDelay = 5000, initialDelayString = "${review.geo.initial-ms:5000}")
    public void retryChanges() {
        if (shops.pendingGeoFlag() != null) drain();
    }

    /**
     * 写锁内重新获取任务及最新归属，重复投递只删除过时归属，不影响已迁回的商铺。
     * @return 当前节点已经处理完积压任务时返回 true，未获锁时返回 false
     */
    private boolean drain() {
        var lock = locks.getLock(SHOP_GEO_KEY + "writer");
        // 其他节点正在修复时，查询直接使用数据库，不排队等待整批同步。
        if (!lock.tryLock()) return false;
        try {
            var tasks = shops.pendingGeo();
            if (tasks.isEmpty()) return true;
            String active = redis.opsForValue().get(ACTIVE);
            // 没有已发布版本时，下次重建从数据库读取全部已提交变更。
            if (active != null) {
                List<Shop> previous = new ArrayList<>();
                for (var task : tasks) {
                    String[] fields = task.payload().split(":", 3);
                    previous.add(new Shop().setId(Long.valueOf(fields[0])).setTypeId(Long.valueOf(fields[1]))
                            .setCity(fields[2].isEmpty() ? null : fields[2]));
                }
                Map<Long, Shop> latest = new HashMap<>();
                for (Shop shop : shops.selectByIds(previous.stream().map(Shop::getId).distinct().toList())) {
                    latest.put(shop.getId(), shop);
                }
                for (Shop before : previous) {
                    if (!sync(active, before, latest.get(before.getId()))) {
                        // 旧版本无清单或清单丢失，放弃整个版本。
                        redis.delete(ACTIVE);
                        break;
                    }
                }
            }
            if (!lock.isHeldByCurrentThread()) return false;
            shops.acknowledgeGeo(tasks.stream().map(ShopMapper.GeoChange::id).toList());
            return shops.pendingGeoFlag() == null;
        } finally {
            release(lock);
        }
    }

    /**
     * 同步单店涉及的城市、分类与全量索引。
     * @param version 当前版本
     * @param before 旧索引归属
     * @param current 当前商铺，删除后为空
     * @return 清单是否仍存在
     */
    private boolean sync(String version, Shop before, Shop current) {
        String member = before.getId().toString();
        var obsolete = keys(version, before);
        if (current != null && located(current)) {
            for (String index : keys(version, current)) {
                obsolete.remove(index);
                if (!Long.valueOf(1).equals(redis.execute(UPDATE, List.of(SHOP_GEO_KEY + version, index),
                        member, current.getX().toString(), current.getY().toString(),
                        Long.toString(LIFETIME.plusHours(1).toSeconds())))) return false;
            }
        }
        for (String index : obsolete) {
            if (!Long.valueOf(1).equals(redis.execute(UPDATE, List.of(SHOP_GEO_KEY + version, index), member))) return false;
        }
        return true;
    }

    /**
     * 按直线距离升序查询
     * @param typeId 分类，零表示全部
     * @param city 城市，空表示不限
     * @param current 页码
     * @param x 用户经度
     * @param y 用户纬度
     * @param radius 半径，单位米
     * @return 带距离的商铺
     * @throws ShopException 坐标或范围无效
     */
    @Override
    public List<Shop> nearby(int typeId, String city, int current, Double x, Double y, int radius) {
        if (!valid(x, y)) throw new ShopException(INVALID_LOCATION);
        if (current < 1 || current > 100 || typeId < 0 || radius < 1 || radius > 10000) {
            throw new ShopException(INVALID_RANGE);
        }
        int start = (current - 1) * DEFAULT_PAGE_SIZE;
        // 事务快照可能含未提交位置，禁止向共享索引发布或确认任务。
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            try {
                if (shops.pendingGeoFlag() == null || drain()) {
                    String version = version(false);
                    if (version == null) return fallback(typeId, city, x, y, radius, start);
                    String index = key(version, city, typeId);
                    var result = indexed(index, typeId, city, start, x, y, radius);
                    // 在搜索后核对清单，覆盖搜索期间键被淘汰以及空页的情况。
                    Long valid = redis.execute(CHECK, List.of(ACTIVE, SHOP_GEO_KEY + version, index),
                            version, result == null ? "bad" : "ok");
                    if (Long.valueOf(1).equals(valid)) return result;
                }
            } catch (DataAccessException | RedisException ex) {
                log.warn("地理索引不可用，改用数据库计算距离", ex);
            }
        }
        return fallback(typeId, city, x, y, radius, start);
    }

    /**
     * 降级时按候选框缩小数据库距离计算范围。
     * @param typeId 分类
     * @param city 城市
     * @param x 经度
     * @param y 纬度
     * @param radius 半径（米）
     * @param start 分页偏移
     * @return 本页商铺
     */
    private List<Shop> fallback(int typeId, String city, double x, double y, int radius, int start) {
        return shops.nearby(typeId, city, x, y, radius, start, DEFAULT_PAGE_SIZE,
                ShopMapper.Bounds.around(x, y, radius));
    }

    /**
     * 只回表本页，校验 Redis 实际坐标而非仅比较距离，避免同城迁移后沿用旧排序。
     * @param index 地理索引键
     * @param typeId 分类，零表示全部
     * @param city 城市，空表示不限
     * @param start 跳过的记录数
     * @param x 用户经度
     * @param y 用户纬度
     * @param radius 半径，单位米
     * @return 当前页，索引异常时返回 null
     */
    private List<Shop> indexed(String index, int typeId, String city, int start, double x, double y, int radius) {
        var options = GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().includeCoordinates().sortAscending()
                .limit(start + DEFAULT_PAGE_SIZE);
        GeoResults<GeoLocation<String>> hits = redis.opsForGeo().search(index,
                GeoReference.fromCoordinate(x, y), new Distance(radius, DistanceUnit.METERS), options);
        if (hits == null) return null;
        Map<Long, Point> points = new LinkedHashMap<>();
        Map<Long, Double> distances = new HashMap<>();
        int position = 0;
        for (var hit : hits) {
            Long id = memberId(hit.getContent().getName());
            if (id == null) return null;
            if (position++ >= start) {
                points.put(id, hit.getContent().getPoint());
                distances.put(id, hit.getDistance().getValue());
            }
        }
        if (points.isEmpty()) return List.of();
        Map<Long, Shop> found = new HashMap<>();
        for (Shop shop : shops.selectByIds(points.keySet())) {
            Point point = points.get(shop.getId());
            // GEO 每轴使用 26 位编码，允许半个网格的量化误差。
            if (!located(shop) || point == null || Math.abs(point.getX() - shop.getX()) > 0.0000027
                    || Math.abs(point.getY() - shop.getY()) > 0.0000013
                    || (typeId != 0 && shop.getTypeId() != typeId)
                    || (city != null && !city.equals(shop.getCity()))) return null;
            found.put(shop.getId(), shop.setDistance(distances.get(shop.getId())));
        }
        if (found.size() != points.size()) return null;
        return points.keySet().stream().map(found::get).toList();
    }

    /**
     * 仅接受索引写入时使用的正整数十进制形式，防止同一商铺的不同写法重复占位
     * @param member Redis 地理索引成员
     * @return 商铺编号，非法或溢出时返回 null
     */
    private static Long memberId(String member) {
        try {
            long id = Long.parseLong(member);
            return id > 0 && Long.toString(id).equals(member) ? id : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }
}
