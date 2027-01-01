package com.ease2k.life.user;

import com.ease2k.life.user.mapper.UserMapper;
import com.ease2k.life.user.service.PlatformSessionService;
import com.ease2k.life.user.utils.LoginKeys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * 验证点餐请求对父登录的只读校验。
 */
class PlatformSessionServiceTest {
    private static final String PARENT = LoginKeys.LOGIN_USER_KEY + "parent";
    private static final String VERSION = LoginKeys.USER_REVISION_KEY + 7;
    private final UserMapper users = mock();
    private final StringRedisTemplate redis = mock();
    private final ValueOperations<String, String> values = mock();
    private final PlatformSessionService sessions = new PlatformSessionService(redis, users);

    /**
     * 模拟初始版本、改密与封禁缓存命中，均不得续期或删除父键。
     */
    @Test
    void cachedRevision() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(PARENT)).thenReturn("{\"id\":7,\"reviewRevision\":0}");
        when(values.get(VERSION)).thenReturn("0", "1", "BANNED");
        assertThat(sessions.isParentActive(PARENT)).isTrue();
        assertThat(sessions.isParentActive(PARENT)).isFalse();
        assertThat(sessions.isParentActive(PARENT)).isFalse();
        verify(redis, atLeastOnce()).opsForValue();
        verifyNoMoreInteractions(redis);
        verifyNoInteractions(users);
    }

    /**
     * 模拟版本缓存未命中，主库已封禁或找不到用户。
     */
    @Test
    void inactiveAccount() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(PARENT)).thenReturn("{\"id\":7,\"reviewRevision\":0}");
        when(users.activeRevision(7L)).thenReturn(null);
        assertThat(sessions.isParentActive(PARENT)).isFalse();
        verify(users).activeRevision(7L);
    }

    /**
     * 子键缺失或指向其他业务键时禁止读取父登录。
     */
    @Test
    void invalidKey() {
        assertThat(sessions.isParentActive(null)).isFalse();
        assertThat(sessions.isParentActive(LoginKeys.LOGIN_USER_KEY)).isFalse();
        assertThat(sessions.isParentActive(VERSION)).isFalse();
        verifyNoInteractions(redis, users);
    }

    /**
     * 父登录缺失或损坏时，拒绝请求且不查询账号版本。
     * @param json 模拟的父键内容
     */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {" ", "broken", "null", "{}", "{\"id\":7}", "{\"reviewRevision\":0}",
            "{\"id\":true,\"reviewRevision\":0}", "{\"id\":7,\"reviewRevision\":0.1}",
            "{\"id\":7,\"reviewRevision\":9223372036854775808}", "{\"id\":7,\"reviewRevision\":0}{}"})
    void invalidPayload(String json) {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(PARENT)).thenReturn(json);
        assertThat(sessions.isParentActive(PARENT)).isFalse();
        verify(values).get(PARENT);
        verifyNoMoreInteractions(values);
        verifyNoInteractions(users);
    }
}
