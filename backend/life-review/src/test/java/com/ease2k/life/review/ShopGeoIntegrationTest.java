package com.ease2k.life.review;

import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.mapper.ShopMapper;
import com.ease2k.life.review.interceptor.RefreshTokenInterceptor;
import com.ease2k.life.review.mapper.CacheInvalidationMapper;
import com.ease2k.life.user.service.PlatformSessionService;
import com.ease2k.life.user.mapper.UserMapper;
import org.springframework.mock.web.MockHttpServletRequest;
import com.ease2k.life.merchant.service.ShopGeoService;
import com.ease2k.life.merchant.service.ShopService;
import com.ease2k.life.merchant.service.impl.ShopGeoServiceImpl;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;

import static com.ease2k.life.merchant.constant.ShopMessageConstant.*;
import static com.ease2k.life.review.utils.RedisConstants.SHOP_GEO_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 使用独立 MySQL 和 Redis 验证附近商铺查询和位置变更
 */
@Tag("review-db")
@EnabledIfSystemProperty(named = "sale.test.port", matches = "[0-9]+")
@Tag("redis")
@EnabledIfSystemProperty(named = "cache.test.port", matches = "[0-9]+")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:${sale.test.port}/review_sale_test?serverTimezone=UTC",
        "spring.datasource.username=root", "spring.datasource.password=",
        "spring.data.redis.host=127.0.0.1", "spring.data.redis.port=${cache.test.port}", "spring.data.redis.password=",
        "review.seckill.consumer=false", "review.email-hmac-secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        // 手动触发第二个实例的重试，避免定时任务抢先消费故障样本。
        "review.geo.initial-ms=600000", "logging.level.com.ease2k.life.review=INFO"
})
class ShopGeoIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ShopGeoService geo;
    @Autowired ShopService shops;
    @Autowired ShopMapper mapper;
    @Autowired RedissonClient locks;
    @Autowired CacheInvalidationMapper invalidations;
    @Autowired TransactionTemplate tx;
    @Autowired StringRedisTemplate redis;

    /**
     * 使用示例店铺的真实坐标校验分类、距离单位、跨页顺序和越界页
     * @throws Exception 请求或响应解析失败
     */
    @Test
    void nearbyPages() throws Exception {
        // 清除独立测试实例的入口，模拟首个请求触发分批导入。
        redis.delete(SHOP_GEO_KEY + "active");
        var first = geo.nearby(0, "武汉", 1, 114.292510, 30.582340, 5000);
        String version = redis.opsForValue().get(SHOP_GEO_KEY + "active");
        assertThat(redis.opsForZSet().size(SHOP_GEO_KEY + version + ":武汉:0")).isGreaterThan(5);
        var second = geo.nearby(0, "武汉", 2, 114.292510, 30.582340, 5000);
        assertThat(first).hasSize(5);
        assertThat(second).hasSize(5);
        var all = new ArrayList<>(first);
        all.addAll(second);
        assertThat(all).extracting(Shop::getId).doesNotHaveDuplicates();
        assertThat(all).extracting(Shop::getDistance).isSorted();
        assertThat(first.getFirst().getDistance()).isLessThan(1.0);
        assertThat(geo.nearby(0, "天津", 1, 114.292510, 30.582340, 5000)).isEmpty();
        // 同城按距离排序，异地坐标不能命中；旧杭州样例不再出现在商铺列表。
        assertThat(geo.nearby(0, "天津", 1, 117.184650, 39.133820, 100))
                .extracting(Shop::getId).containsExactly(6L);
        mvc.perform(get("/shop/of/name?city=杭州市")).andExpect(jsonPath("$.data").isEmpty());
        assertThat(geo.nearby(0, null, 100, 114.292510, 30.582340, 5000)).isEmpty();
        mvc.perform(get("/shop/of/type?typeId=1&city=武汉市&x=114.292510&y=30.582340&radius=10"))
                .andExpect(jsonPath("$.data.length()").value(1)).andExpect(jsonPath("$.data[0].id").value(1));
        mvc.perform(get("/shop/of/type?typeId=1&x=120")).andExpect(jsonPath("$.errorMsg").value(INVALID_LOCATION));
        mvc.perform(get("/shop/of/type?typeId=1&x=120&y=86")).andExpect(jsonPath("$.errorMsg").value(INVALID_LOCATION));
        mvc.perform(get("/shop/of/type?typeId=1&x=120&y=30&radius=10001"))
                .andExpect(jsonPath("$.errorMsg").value(INVALID_RANGE));
        mvc.perform(get("/shop/of/type?typeId=1&city=武汉"))
                .andExpect(jsonPath("$.data[0].id").value(1)).andExpect(jsonPath("$.data[0].distance").doesNotExist());
    }

    /**
     * 模拟首屏前混入非法成员，验证翻页、首屏降级及后续索引重建
     * @throws Exception 附近商铺请求失败
     */
    @Test
    void invalidMemberRecovery() throws Exception {
        geo.rebuild();
        String active = SHOP_GEO_KEY + "active";
        String version = redis.opsForValue().get(active);
        String index = SHOP_GEO_KEY + version + ":武汉:0";
        String path = "/shop/of/type?typeId=0&city=武汉&x=114.292510&y=30.582340&radius=5000";
        var second = mapper.nearby(0, "武汉", 114.292510, 30.582340, 5000, 5, 5,
                ShopMapper.Bounds.around(114.292510, 30.582340, 5000));
        // 非规范编号与真实的 1 号店指向同一行，跳过前五个成员后仍会挤占分页位置。
        try {
            redis.opsForGeo().add(index, new Point(114.292510, 30.582340), "01");
            mvc.perform(get(path).param("current", "2"))
                    .andExpect(jsonPath("$.data.length()").value(5))
                    .andExpect(jsonPath("$.data[0].id").value(second.getFirst().getId()));
            mvc.perform(get(path)).andExpect(jsonPath("$.data[0].id").value(1));
            String repaired = redis.opsForValue().get(active);
            assertThat(repaired).isNotNull().isNotEqualTo(version);
            redis.opsForGeo().add(SHOP_GEO_KEY + repaired + ":武汉:0", new Point(114.292510, 30.582340), "bad");
            mvc.perform(get(path)).andExpect(jsonPath("$.data.length()").value(5))
                    .andExpect(jsonPath("$.data[0].id").value(1));
            mvc.perform(get(path)).andExpect(jsonPath("$.data[0].id").value(1));
            assertThat(redis.opsForValue().get(active)).isNotNull().isNotEqualTo(repaired);
        } finally {
            // 断言失败时也清理测试入口，避免污染同一临时实例中的其他用例。
            redis.delete(active);
        }
    }

    /**
     * 模拟 Redis 连接失败，校验真实 MySQL 计算的米数和排序
     */
    @Test
    void fallback() {
        var unavailable = mock(StringRedisTemplate.class);
        when(unavailable.opsForValue()).thenThrow(new RedisConnectionFailureException("测试断连"));
        // 携带令牌时也能访问公开查询，写操作仍须经过原登录校验。
        var interceptor = new RefreshTokenInterceptor(
                    new PlatformSessionService(unavailable, org.mockito.Mockito.mock(UserMapper.class)));
        var request = new MockHttpServletRequest("GET", "/shop/of/type");
        request.setServletPath("/shop/of/type");
        request.addHeader("authorization", "test");
        assertThat(interceptor.preHandle(request, null, null)).isTrue();
        request.setMethod("PUT");
        assertThatThrownBy(() -> interceptor.preHandle(request, null, null))
                .isInstanceOf(RedisConnectionFailureException.class);
        var fallback = new ShopGeoServiceImpl(mapper, unavailable, mock(RedissonClient.class));
        var result = fallback.nearby(0, "武汉", 1, 114.292510, 30.582340, 5000);
        assertThat(result).hasSize(5);
        assertThat(result.getFirst().getDistance()).isLessThan(1.0);
        assertThat(result.get(1).getDistance()).isBetween(10.0, 1000.0);
        assertThat(result).extracting(Shop::getId).containsExactlyElementsOf(
                geo.nearby(0, "武汉", 1, 114.292510, 30.582340, 5000).stream().map(Shop::getId).toList());
    }

    /**
     * 新增、回滚、跨城市分类迁移和删除只影响已提交的位置
     */
    @Test
    void syncAfterCommit() {
        geo.rebuild();
        Shop shop = new Shop().setName("测试商铺").setArea("测试").setAddress("测试").setImages("/test")
                .setSold(0).setComments(0).setScore(0)
                .setCity("武汉").setTypeId(1L).setX(114.31).setY(30.52);
        assertThat(shops.save(shop)).isTrue();
        try {
            tx.executeWithoutResult(status -> {
                shops.updateById(new Shop().setId(shop.getId()).setX(117.0));
                status.setRollbackOnly();
            });
            assertThat(geo.nearby(1, "武汉", 1, 114.31, 30.52, 100)).extracting(Shop::getId).contains(shop.getId());
            shops.updateById(new Shop().setId(shop.getId()).setCity("南京").setTypeId(2L).setX(118.78).setY(32.04));
            assertThat(geo.nearby(1, "武汉", 1, 114.31, 30.52, 100)).isEmpty();
            assertThat(geo.nearby(2, null, 1, 118.78, 32.04, 100)).extracting(Shop::getId).contains(shop.getId());
            assertThat(geo.nearby(0, "南京", 1, 118.78, 32.04, 100)).hasSize(1);
        } finally {
            shops.removeById(shop.getId());
        }
        assertThat(geo.nearby(0, null, 1, 118.78, 32.04, 100)).isEmpty();
    }

    /**
     * 模拟索引整体丢失、少一个合法成员和旧版无清单，故障首请求即回源，下一次重建。
     */
    @Test
    void missingIndexRecovery() {
        String active = SHOP_GEO_KEY + "active";
        geo.rebuild();
        for (int loss = 0; loss < 3; loss++) {
            String version = redis.opsForValue().get(active);
            String index = SHOP_GEO_KEY + version + ":武汉:0";
            if (loss == 0) redis.delete(index);
            if (loss == 1) redis.opsForGeo().remove(index, "1");
            if (loss == 2) redis.delete(SHOP_GEO_KEY + version);
            assertThat(geo.nearby(0, "武汉", 1, 114.292510, 30.582340, 10))
                    .extracting(Shop::getId).containsExactly(1L);
            assertThat(redis.hasKey(active)).isFalse();
            assertThat(geo.nearby(0, "武汉", 1, 114.292510, 30.582340, 10))
                    .extracting(Shop::getId).containsExactly(1L);
            assertThat(redis.opsForValue().get(active)).isNotNull().isNotEqualTo(version);
        }
        // 未建立过的城市索引允许返回空，不应该反复废弃正常版本。
        String healthy = redis.opsForValue().get(active);
        assertThat(geo.nearby(0, "无商铺城市", 1, 114.292510, 30.582340, 10)).isEmpty();
        assertThat(redis.opsForValue().get(active)).isEqualTo(healthy);
    }

    /**
     * 保持成员总数和城市分类不变，篡改一条 GEO 坐标后不能返回半径外的店。
     */
    @Test
    void staleCoordinates() {
        geo.rebuild();
        String active = SHOP_GEO_KEY + "active";
        String version = redis.opsForValue().get(active);
        redis.opsForGeo().add(SHOP_GEO_KEY + version + ":武汉:0", new Point(114.31, 30.52), "1");
        assertThat(geo.nearby(0, "武汉", 1, 114.31, 30.52, 100))
                .extracting(Shop::getId).doesNotContain(1L);
        assertThat(redis.hasKey(active)).isFalse();
        assertThat(geo.nearby(0, "武汉", 1, 114.292510, 30.582340, 10))
                .extracting(Shop::getId).containsExactly(1L);
    }

    /**
     * 同城迁移提交后模拟同步断连，另一个服务对象通过共享数据库和 Redis 接手重放。
     */
    @Test
    void replayOnAnotherInstance() {
        geo.rebuild();
        Shop shop = new Shop().setName("迁移测试").setArea("测试").setAddress("测试").setImages("/test")
                .setSold(0).setComments(0).setScore(0).setCity("武汉").setTypeId(1L).setX(114.31).setY(30.52);
        shops.save(shop);
        try {
            assertThat(geo.nearby(1, "武汉", 1, 114.31, 30.52, 100)).extracting(Shop::getId).contains(shop.getId());
            String version = redis.opsForValue().get(SHOP_GEO_KEY + "active");
            tx.executeWithoutResult(status -> {
                shops.updateById(new Shop().setId(shop.getId()).setX(114.32));
                status.setRollbackOnly();
            });
            assertThat(mapper.pendingGeo()).isEmpty();
            shops.updateById(new Shop().setId(shop.getId()).setX(114.33));
            var unavailable = mock(StringRedisTemplate.class);
            when(unavailable.opsForValue()).thenThrow(new RedisConnectionFailureException("模拟提交后断连"));
            var broken = new ShopGeoServiceImpl(mapper, unavailable, locks);
            assertThat(broken.nearby(1, "武汉", 1, 114.33, 30.52, 100)).extracting(Shop::getId).contains(shop.getId());
            assertThat(mapper.pendingGeo()).hasSize(1);
            assertThat(invalidations.pending()).extracting(CacheInvalidationMapper.Task::cacheKey)
                    .doesNotContain(SHOP_GEO_KEY + "pending");
            // 另一节点持有写锁时，读请求直接回源，不能误确认尚未完成的同步。
            var busyLocks = mock(RedissonClient.class);
            var writer = mock(org.redisson.api.RLock.class);
            when(busyLocks.getLock(SHOP_GEO_KEY + "writer")).thenReturn(writer);
            when(writer.tryLock()).thenReturn(false);
            var reader = new ShopGeoServiceImpl(mapper, redis, busyLocks);
            assertThat(reader.nearby(1, "武汉", 1, 114.33, 30.52, 100)).extracting(Shop::getId).contains(shop.getId());
            verify(writer).tryLock();
            assertThat(mapper.pendingGeo()).hasSize(1);
            var other = new ShopGeoServiceImpl(mapper, redis, locks);
            other.retryChanges();
            assertThat(mapper.pendingGeo()).isEmpty();
            assertThat(other.nearby(1, "武汉", 1, 114.33, 30.52, 100)).extracting(Shop::getId).contains(shop.getId());
            assertThat(other.nearby(1, "武汉", 1, 114.31, 30.52, 100)).extracting(Shop::getId).doesNotContain(shop.getId());
            assertThat(redis.opsForValue().get(SHOP_GEO_KEY + "active")).isEqualTo(version);
        } finally {
            shops.removeById(shop.getId());
            geo.nearby(1, "武汉", 1, 114.33, 30.52, 100);
        }
    }
}
