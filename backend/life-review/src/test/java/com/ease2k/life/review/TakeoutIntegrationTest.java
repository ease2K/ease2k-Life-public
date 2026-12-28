package com.ease2k.life.review;

import com.ease2k.life.review.service.TakeoutStatusClient;
import com.ease2k.life.review.cache.CacheClient;
import com.ease2k.life.review.mapper.CacheInvalidationMapper;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.MockMvc;

import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.time.Duration;

import static org.mockito.Mockito.*;
import java.util.UUID;

import static com.ease2k.life.merchant.constant.ShopMessageConstant.*;
import static com.ease2k.life.review.utils.RedisConstants.LOGIN_USER_KEY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 在独立 MySQL 和 Redis 上验证商铺详情、登录及开通状态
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
        "review.takeout.status-url=http://127.0.0.1:8080/user/shop/status",
        "review.takeout.shop-id=25", "review.takeout.h5-url=http://127.0.0.1:5174/",
        "review.seckill.consumer=false", "review.email-hmac-secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "logging.level.com.ease2k.life.review=INFO"
})
class TakeoutIntegrationTest {
    @MockitoBean TakeoutStatusClient client;
    @Autowired MockMvc mvc;
    @Autowired StringRedisTemplate redis;
    @Autowired CacheClient cache;
    @Autowired CacheInvalidationMapper tasks;
    @Autowired TransactionTemplate tx;

    /**
     * 验证分类缓存冷热响应一致，并在事务提交后清除旧列表与回填资格。
     * @throws Exception 接口请求失败
     */
    @Test
    void cachedTypes() throws Exception {
        var first = mvc.perform(get("/shop-type/list")).andExpect(jsonPath("$.data[0].id").isNumber())
                .andReturn().getResponse().getContentAsString();
        assertThat(redis.hasKey("cache:shop-types:all")).isTrue();
        mvc.perform(get("/shop-type/list")).andExpect(content().json(first));
        // 回滚的分类调整不能留下补偿任务，也不能清空有效列表。
        cache.retryInvalidations();
        tx.executeWithoutResult(status -> {
            cache.evictTypes();
            assertThat(tasks.pending()).hasSize(1);
            status.setRollbackOnly();
        });
        assertThat(tasks.pending()).isEmpty();
        assertThat(redis.hasKey("cache:shop-types:all")).isTrue();
        tx.executeWithoutResult(status -> {
            cache.evictTypes();
            assertThat(redis.hasKey("cache:shop-types:all")).isTrue();
        });
        assertThat(redis.hasKey("cache:shop-types:all")).isFalse();
        cache.retryInvalidations();
        assertThat(tasks.pending()).isEmpty();
    }

    /**
     * 验证推荐首位、跨页衔接、关键词筛选与城市隔离
     * @throws Exception 请求失败
     */
    @Test
    void featuredRestaurant() throws Exception {
        mvc.perform(get("/shop/of/name")).andExpect(jsonPath("$.data[0].id").value(25))
                .andExpect(jsonPath("$.data[0].name").value("ease2k-Takeout"))
                .andExpect(jsonPath("$.data[0].images").value("/customer-kitchen.webp"))
                .andExpect(jsonPath("$.data[9].id").value(9));
        mvc.perform(get("/shop/of/name?current=2")).andExpect(jsonPath("$.data[0].id").value(10));
        // 末页不重复置顶店，超出末页不补回置顶店。
        mvc.perform(get("/shop/of/name?current=3")).andExpect(jsonPath("$.data.length()").value(5))
                .andExpect(jsonPath("$.data[4].id").value(24));
        mvc.perform(get("/shop/of/name?current=4")).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/shop/of/name?city=武汉")).andExpect(jsonPath("$.data[0].id").value(25));
        mvc.perform(get("/shop/of/name?city=天津")).andExpect(jsonPath("$.data[0].id").value(6));
        mvc.perform(get("/shop/of/name?name=藕汤")).andExpect(jsonPath("$.data[0].id").value(1));
    }

    /**
     * 仅试点商铺公开入口，绕过页面直接请求也要经过登录和开通检查
     * @throws Exception 请求失败
     */
    @Test
    void singleShop() throws Exception {
        for (int id = 1; id <= 25; id++) {
            var detail = mvc.perform(get("/shop/" + id)).andExpect(jsonPath("$.data.id").value(id))
                    .andExpect(jsonPath("$.data.services.length()").value(id == 25 ? 1 : 0));
            if (id == 25) detail.andExpect(jsonPath("$.data.services[0].type").value("TAKEOUT"))
                    .andExpect(jsonPath("$.data.services[0].enabled").value(true));
        }
        mvc.perform(post("/shop/25/takeout")).andExpect(status().isUnauthorized());
        // 游客只能读状态。未开通商户、匿名跳转均不访问外卖平台。
        mvc.perform(get("/shop/1/takeout/status")).andExpect(jsonPath("$.data").value("DISABLED"));
        verifyNoInteractions(client);
        URI endpoint = URI.create("http://127.0.0.1:8080/user/shop/status");
        when(client.read(endpoint)).thenReturn(TakeoutStatusClient.Status.OPEN);
        mvc.perform(get("/shop/25/takeout/status")).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data").value("OPEN"));
        String token = UUID.randomUUID().toString();
        redis.opsForValue().set(LOGIN_USER_KEY + token, "{\"id\":1}", Duration.ofMinutes(1));
        try {
            mvc.perform(post("/shop/25/takeout").header("authorization", token).param("url", "https://example.org"))
                    .andExpect(jsonPath("$.data").value("http://127.0.0.1:5174/"));
            mvc.perform(post("/shop/1/takeout").header("authorization", token))
                    .andExpect(jsonPath("$.errorMsg").value(TAKEOUT_UNAVAILABLE));
            mvc.perform(post("/shop/999999/takeout").header("authorization", token))
                    .andExpect(jsonPath("$.errorMsg").value(SHOP_NOT_FOUND));
            // 即使详情已缓存，营业状态变化后旧入口也不能继续进入。
            for (var state : new TakeoutStatusClient.Status[]{TakeoutStatusClient.Status.CLOSED,
                    TakeoutStatusClient.Status.UNKNOWN}) {
                when(client.read(endpoint)).thenReturn(state);
                mvc.perform(get("/shop/25/takeout/status")).andExpect(jsonPath("$.data").value(state.name()));
                mvc.perform(post("/shop/25/takeout").header("authorization", token))
                        .andExpect(jsonPath("$.success").value(false))
                        .andExpect(jsonPath("$.errorMsg").value(state == TakeoutStatusClient.Status.CLOSED
                                ? TAKEOUT_CLOSED : TAKEOUT_STATUS_UNKNOWN));
            }
        } finally {
            redis.delete(LOGIN_USER_KEY + token);
        }
    }
}
