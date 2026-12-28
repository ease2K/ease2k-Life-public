package com.ease2k.life.review;

import com.ease2k.life.review.mapper.CacheInvalidationMapper;
import com.ease2k.life.review.service.TakeoutStatusClient;

import com.ease2k.life.review.cache.CacheClient;
import com.ease2k.life.review.controller.ShopController;
import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.exception.ShopException;
import com.ease2k.life.review.handler.GlobalExceptionHandler;
import com.ease2k.life.review.handler.ShopExceptionHandler;
import com.ease2k.life.merchant.mapper.ShopMapper;
import com.ease2k.life.merchant.service.ShopGeoService;
import com.ease2k.life.review.service.TakeoutService;
import org.springframework.mock.env.MockEnvironment;
import com.ease2k.life.merchant.service.impl.ShopServiceImpl;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.script.RedisScript;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 验证商铺详情缓存与接口异常响应
 */
@ExtendWith(MockitoExtension.class)
class ShopDetailTest {

    private static final String KEY = "cache:shop:1";
    private static final String TOKEN = "review:publish:cache:shop:1";
    @Mock private RedissonClient locks;
    @Mock private RLock lock;
    @Mock private ShopMapper mapper;
    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> values;
    private final ShopServiceImpl service = new ShopServiceImpl();
    private MockMvc mvc;

    /**
     * 使用真实控制器、服务和异常处理器，仅模拟存储层
     */
    @BeforeEach
    void setup() {
        // 显式注入 MyBatis-Plus 父类中的泛型 Mapper。
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "geo", mock(ShopGeoService.class));
        ReflectionTestUtils.setField(service, "cacheClient", new CacheClient(redis, locks, org.mockito.Mockito.mock(CacheInvalidationMapper.class)));
        ShopController controller = new ShopController();
        controller.shopService = service;
        ReflectionTestUtils.setField(controller, "takeoutService",
                new TakeoutService(1, "http://127.0.0.1:5174/", new MockEnvironment(), mock(TakeoutStatusClient.class)));
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler(), new ShopExceptionHandler()).build();
    }

    /**
     * 复用首次查询写入的 JSON，验证命中时保留时间字段且不再查库
     * @throws Exception 并发任务或请求执行失败
     */
    @Test
    void cacheShop() throws Exception {
        Shop shop = new Shop().setId(1L).setName("茶馆").setCreateTime(LocalDateTime.of(2026, 1, 1, 12, 0));
        when(redis.opsForValue()).thenReturn(values);
        when(locks.getLock("review:lock:cache:shop:1")).thenReturn(lock);
        when(lock.tryLock()).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(mapper.selectById(1L)).thenReturn(shop);
        mvc.perform(get("/shop/1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.data.name").value("茶馆"));

        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> ttl = ArgumentCaptor.forClass(String.class);
        verify(redis).execute(ArgumentMatchers.<RedisScript<Long>>notNull(), eq(List.of(TOKEN, KEY)), anyString(), json.capture(), ttl.capture());
        assertThat(json.getValue()).doesNotContain("services", "TAKEOUT", "5174");
        assertThat(Long.parseLong(ttl.getValue())).isBetween(1_800_000L, 1_980_000L);
        when(values.get(KEY)).thenReturn(json.getValue());
        assertThat(service.queryShopById(1L)).isEqualTo(shop);
        verify(mapper).selectById(1L);
    }

    /**
     * 空值只缓存 2 分钟，两次查询应返回相同业务提示
     * @throws Exception 并发任务或请求执行失败
     */
    @Test
    void cacheMissingShop() throws Exception {
        when(redis.opsForValue()).thenReturn(values);
        when(locks.getLock("review:lock:cache:shop:1")).thenReturn(lock);
        when(lock.tryLock()).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(values.get(KEY)).thenReturn(null, null, "");
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/shop/1")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.errorMsg").value("商铺不存在"))
                    .andExpect(result -> assertThat(result.getResolvedException()).isInstanceOf(ShopException.class));
        }
        verify(mapper).selectById(1L);
        verify(redis).execute(ArgumentMatchers.<RedisScript<Long>>notNull(), eq(List.of(TOKEN, KEY)), anyString(), eq(""), eq("120000"));
    }

    /**
     * 存储层异常由全局处理器兜底
     * @throws Exception 并发任务或请求执行失败
     */
    @Test
    void systemFailure() throws Exception {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(KEY)).thenThrow(new IllegalStateException());
        mvc.perform(get("/shop/1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("服务器异常"));
    }

    /**
     * 只有更新成功才删除详情缓存
     */
    @Test
    void invalidateUpdatedShop() {
        Shop shop = new Shop().setId(1L);
        when(mapper.updateById(shop)).thenReturn(0, 1);
        assertThat(service.updateById(shop)).isFalse();
        verifyNoInteractions(redis);
        assertThat(service.updateById(shop)).isTrue();
        verify(redis).delete(List.of(KEY, TOKEN));
    }

    /**
     * 新增后按数据库回填的主键清除空值
     */
    @Test
    void invalidateNewShop() {
        Shop shop = new Shop();
        when(mapper.insert(shop)).thenAnswer(invocation -> {
            shop.setId(1L);
            return 1;
        });
        assertThat(service.save(shop)).isTrue();
        verify(redis).delete(List.of(KEY, TOKEN));
    }
}
