package com.ease2k.life.user;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * 固定迁移前的 Redis 存储格式和注销范围。
 */
class CustomerSessionServiceTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final CustomerSessionService sessions = new CustomerSessionService(redis);

    /**
     * 模拟旧会话，父登录失效时拒绝访问，点餐注销仅删除子键。
     */
    @Test
    @SuppressWarnings("unchecked")
    void existingSession() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        String selector = "42.11111111-2222-3333-4444-555555555555";
        String proof = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
        String key = "life:customer:" + selector + ":" + proof;
        when(values.get(key)).thenReturn("login:token:parent");
        when(redis.hasKey("login:token:parent")).thenReturn(false, true);
        assertThat(sessions.authenticate(selector, proof, true)).isEmpty();
        verify(redis, never()).delete(key);
        assertThat(sessions.authenticate(selector, proof, true)).hasValue(42L);
        verify(redis).delete(key);
        verify(redis, never()).delete("login:token:parent");
    }

    /**
     * 新会话继续使用原有父键和有效期，日志不输出浏览器凭据。
     */
    @Test
    @SuppressWarnings("unchecked")
    void issuedSession() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        var session = sessions.issue(42L, "parent");
        assertThat(session.selector()).startsWith("42.");
        assertThat(session.toString()).doesNotContain(session.proof());
        verify(values).set("life:customer:" + session.selector() + ":" + session.proof(),
                "login:token:parent", java.time.Duration.ofHours(24));
    }

    /**
     * 无凭据或非法编号不应访问 Redis。
     */
    @Test
    void malformedSession() {
        assertThat(sessions.authenticate("42.11111111-2222-3333-4444-555555555555", null, false)).isEmpty();
        assertThat(sessions.authenticate("0.11111111-2222-3333-4444-555555555555",
                "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee", false)).isEmpty();
        verifyNoInteractions(redis);
    }
}
