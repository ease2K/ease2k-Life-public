package com.ease2k.life.review.service;

import com.ease2k.life.merchant.service.ShopService;

import com.ease2k.life.review.controller.UvController;
import com.ease2k.life.merchant.exception.ShopException;
import com.ease2k.life.review.handler.ShopExceptionHandler;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.ease2k.life.merchant.constant.ShopMessageConstant.SHOP_NOT_FOUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 访客统计接口及 Redis 去重测试
 */
class UvTest {
    /**
     * 验证上报必须携带标识，查询不写入，不存在的商铺沿用商铺异常响应
     * @throws Exception 模拟请求失败
     */
    @Test
    void routes() throws Exception {
        var service = mock(UvService.class);
        UUID visitor = UUID.randomUUID();
        when(service.today(null, visitor)).thenReturn(3L);
        when(service.today(8L, visitor)).thenReturn(2L);
        when(service.today(9L, visitor)).thenThrow(new ShopException(SHOP_NOT_FOUND));
        var mvc = MockMvcBuilders.standaloneSetup(new UvController(service))
                .setControllerAdvice(new ShopExceptionHandler()).build();
        mvc.perform(post("/uv")).andExpect(status().isBadRequest());
        mvc.perform(post("/uv").header("X-Visitor-Id", visitor)).andExpect(jsonPath("$.data").value(3));
        mvc.perform(post("/uv/shop/8").header("X-Visitor-Id", visitor)).andExpect(jsonPath("$.data").value(2));
        mvc.perform(post("/uv/shop/9").header("X-Visitor-Id", visitor)).andExpect(jsonPath("$.success").value(false));
        mvc.perform(get("/uv")).andExpect(jsonPath("$.data").value(0));
        mvc.perform(get("/uv/shop/8")).andExpect(jsonPath("$.data").value(0));
        verify(service).today(null, null);
        verify(service).today(8L, null);
    }

    /**
     * 使用独立空 Redis 验证并发去重、跨店隔离、日期切换和过期时间
     */
    @Test
    @Tag("redis")
    @EnabledIfSystemProperty(named = "cache.test.port", matches = "[0-9]+")
    void dailyCounts() {
        var factory = new LettuceConnectionFactory("127.0.0.1", Integer.getInteger("cache.test.port"));
        factory.afterPropertiesSet();
        try {
            var redis = new StringRedisTemplate(factory);
            var service = new UvService(redis, mock(ShopService.class));
            var day = LocalDate.of(2026, 12, 31);
            var first = new UUID(0, 1);
            var second = new UUID(0, 2);
            IntStream.range(0, 16).parallel().forEach(i -> service.count(null, first, day));
            assertThat(service.count(null, null, day)).isOne();
            assertThat(service.count(null, second, day)).isEqualTo(2);
            assertThat(service.count(1L, first, day)).isOne();
            assertThat(service.count(1L, first, day)).isOne();
            assertThat(service.count(2L, second, day)).isOne();
            assertThat(service.count(null, null, day.plusDays(1))).isZero();
            assertThat(service.count(null, first, day.plusDays(1))).isOne();
            assertThat(redis.getExpire("review:uv:shop:1:" + day)).isBetween(1L, 172800L);
        } finally {
            factory.destroy();
        }
    }
}
