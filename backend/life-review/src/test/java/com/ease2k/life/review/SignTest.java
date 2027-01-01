package com.ease2k.life.review;

import com.ease2k.life.review.controller.SignController;
import com.ease2k.life.review.interceptor.LoginInterceptor;
import com.ease2k.life.review.interceptor.RefreshTokenInterceptor;
import com.ease2k.life.user.service.PlatformSessionService;
import com.ease2k.life.user.mapper.UserMapper;
import com.ease2k.life.review.service.SignService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.IntStream;

import static com.ease2k.life.review.utils.RedisConstants.LOGIN_USER_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 签到接口权限与真实 Redis 位图边界测试
 */
class SignTest {

    /**
     * 未登录时禁止签到和读取连续天数
     * @throws Exception 模拟请求失败
     */
    @Test
    void requiresLogin() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new SignController(mock(SignService.class)))
                .addInterceptors(new LoginInterceptor()).build();
        mvc.perform(post("/user/sign")).andExpect(status().isUnauthorized());
        mvc.perform(get("/user/sign/calendar")).andExpect(status().isUnauthorized());
        mvc.perform(get("/user/sign/count")).andExpect(status().isUnauthorized());
    }

    /**
     * 使用独立 Redis 验证账号隔离、并发幂等、断签和跨月统计
     * @throws Exception 模拟请求失败
     */
    @Test
    @Tag("redis")
    @EnabledIfSystemProperty(named = "cache.test.port", matches = "[0-9]+")
    void bitmapAndStreak() throws Exception {
        var factory = new LettuceConnectionFactory("127.0.0.1", Integer.getInteger("cache.test.port"));
        factory.afterPropertiesSet();
        try {
            var redis = new StringRedisTemplate(factory);
            var service = new SignService(redis);
            long id = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE - 2);
            LocalDate start = LocalDate.of(2023, 12, 31);
            LocalDate end = LocalDate.of(2024, 3, 1);
            // 跳过 12 月 30 日，前一天的记录不能计入跨年连续天数。
            service.sign(id, start.minusDays(2));
            start.datesUntil(end).forEach(day -> service.sign(id, day));
            assertThat(redis.opsForValue().getBit("sign:" + id + ":2023-12", 30)).isTrue();
            // 月初和月末之间存在断签，闰日及不同账号独立读取。
            assertThat(service.signedDays(id, start)).containsExactly(29, 31);
            assertThat(service.signedDays(id, end.minusDays(1))).hasSize(29).endsWith(29);
            assertThat(service.signedDays(id + 1, start)).isEmpty();
            assertThat(service.count(id, end)).isZero();
            IntStream.range(0, 16).parallel().forEach(i -> service.sign(id, end));
            assertThat(service.count(id, end)).isEqualTo(62);
            assertThat(service.count(id + 1, end)).isZero();

            // 模拟有效令牌，客户端伪造的用户参数不能改变签到归属。
            String token = UUID.randomUUID().toString();
            redis.opsForValue().set(LOGIN_USER_KEY + token, "{\"id\":" + (id + 1) + "}");
            // 升级前的令牌缺少版本，仅在账号尚未经历封禁时兼容。
            var users = org.mockito.Mockito.mock(UserMapper.class);
            org.mockito.Mockito.when(users.activeRevision(id + 1)).thenReturn(0L);
            var sessions = new PlatformSessionService(redis, users);
            var mvc = MockMvcBuilders.standaloneSetup(new SignController(service))
                    .addInterceptors(new RefreshTokenInterceptor(sessions), new LoginInterceptor()).build();
            for (int i = 0; i < 2; i++) {
                mvc.perform(post("/user/sign").header("authorization", token).param("userId", "1"))
                        .andExpect(jsonPath("$.success").value(true));
            }
            mvc.perform(get("/user/sign/count").header("authorization", token))
                    .andExpect(jsonPath("$.data").value(1));
            org.mockito.Mockito.verify(users).activeRevision(id + 1);
            // 模拟封禁写路径提交后同步清除版本缓存。
            org.mockito.Mockito.when(users.activeRevision(id + 1)).thenReturn(2L);
            sessions.evictRevision(id + 1);
            mvc.perform(get("/user/sign/count").header("authorization", token))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isUnauthorized());
        } finally {
            factory.destroy();
        }
    }
}
