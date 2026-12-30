package com.ease2k.life.merchant.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.exception.ShopException;
import com.ease2k.life.merchant.mapper.ShopMapper;
import com.ease2k.life.merchant.service.ShopGeoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RedissonClient;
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
import org.springframework.transaction.support.TransactionSynchronization;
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
    // 增量同步失败后，本实例下一次请求触发全量修复。
    private volatile boolean repairNeeded;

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
     */
    private void add(String version, List<Shop> batch) {
        Map<String, Map<String, Point>> groups = new HashMap<>();
        for (Shop shop : batch) {
            if (!located(shop)) continue;
            for (String key : keys(version, shop)) {
                groups.computeIfAbsent(key, ignored -> new HashMap<>())
                        .put(shop.getId().toString(), new Point(shop.getX(), shop.getY()));
            }
        }
        groups.forEach((key, points) -> {
            redis.opsForGeo().add(key, points);
            redis.expire(key, LIFETIME.plusHours(1));
        });
    }

    /**
     * 分批重建全部城市和分类的索引
     */
    @Override
    public void rebuild() {
        version(true);
    }

    /**
     * 加锁后再次检查，避免多个实例在冷启动时重复导入
     * @param force 是否强制重建
     * @return 可供读取的完整版本
     */
    private String version(boolean force) {
        String active = redis.opsForValue().get(ACTIVE);
        if (!force && !repairNeeded && active != null) return active;
        var lock = locks.getLock(SHOP_GEO_KEY + "writer");
        lock.lock();
        try {
            active = redis.opsForValue().get(ACTIVE);
            if (!force && !repairNeeded && active != null) return active;
            String next = UUID.randomUUID().toString();
            long cursor = 0;
            while (true) {
                var batch = shops.selectList(Wrappers.<Shop>lambdaQuery()
                        .select(Shop::getId, Shop::getTypeId, Shop::getCity, Shop::getX, Shop::getY)
                        .gt(Shop::getId, cursor).orderByAsc(Shop::getId).last("LIMIT " + BATCH_SIZE));
                add(next, batch);
                if (batch.size() < BATCH_SIZE) break;
                cursor = batch.getLast().getId();
            }
            redis.opsForValue().set(ACTIVE, next, LIFETIME);
            repairNeeded = false;
            return next;
        } finally {
            lock.unlock();
        }
    }

    /**
     * 商铺事务提交后同步索引
     * @param before 原商铺，新增时为空
     * @param id 商铺 ID
     */
    @Override
    public void changed(Shop before, long id) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /**
             * 提交后才允许变更位置，回滚时保留原索引
             * @param status 事务完成状态
             */
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) return;
                try {
                    sync(before, id);
                } catch (RuntimeException ex) {
                    repairNeeded = true;
                    log.warn("商铺 {} 位置同步失败，下次查询重建索引", id, ex);
                }
            }
        });
    }

    /**
     * 在写锁内回读最新商铺，兼容部分字段更新和乱序回调
     * @param before 变更前的商铺
     * @param id 商铺 ID
     */
    private void sync(Shop before, long id) {
        var lock = locks.getLock(SHOP_GEO_KEY + "writer");
        lock.lock();
        try {
            String active = redis.opsForValue().get(ACTIVE);
            if (active == null) return;
            Shop current = shops.selectById(id);
            var obsolete = keys(active, before);
            if (current != null && located(current)) {
                add(active, List.of(current));
                obsolete.removeAll(keys(active, current));
            }
            for (String key : obsolete) {
                redis.opsForGeo().remove(key, Long.toString(id));
            }
        } finally {
            lock.unlock();
        }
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
        GeoResults<GeoLocation<String>> hits;
        try {
            var options = GeoSearchCommandArgs.newGeoSearchArgs().includeDistance().sortAscending()
                    .limit(start + DEFAULT_PAGE_SIZE);
            hits = redis.opsForGeo().search(key(version(false), city, typeId),
                    GeoReference.fromCoordinate(x, y), new Distance(radius, DistanceUnit.METERS), options);
        } catch (DataAccessException | RedisException ex) {
            log.warn("地理索引不可用，改用数据库计算距离", ex);
            return shops.nearby(typeId, city, x, y, radius, start, DEFAULT_PAGE_SIZE);
        }
        if (hits == null) return List.of();
        Map<Long, Double> distances = new LinkedHashMap<>();
        // 前页的非法成员也会挤占当前页位置。检查已取回的前缀，最多 500 条，只回表本页。
        int position = 0;
        for (var hit : hits) {
            String member = hit.getContent().getName();
            Long id = memberId(member);
            if (id == null) {
                repairNeeded = true;
                return shops.nearby(typeId, city, x, y, radius, start, DEFAULT_PAGE_SIZE);
            }
            if (position++ >= start) distances.put(id, hit.getDistance().getValue());
        }
        if (distances.isEmpty()) return List.of();
        // 批量回表后恢复距离顺序，旧成员已被删除或迁移时重新按数据库分页。
        Map<Long, Shop> found = new HashMap<>();
        for (Shop shop : shops.selectByIds(distances.keySet())) {
            if (located(shop) && (typeId == 0 || shop.getTypeId() == typeId) && (city == null || city.equals(shop.getCity()))) {
                found.put(shop.getId(), shop);
            }
        }
        if (found.size() != distances.size()) {
            repairNeeded = true;
            return shops.nearby(typeId, city, x, y, radius, start, DEFAULT_PAGE_SIZE);
        }
        return distances.entrySet().stream()
                .map(entry -> found.get(entry.getKey()).setDistance(entry.getValue())).toList();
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
