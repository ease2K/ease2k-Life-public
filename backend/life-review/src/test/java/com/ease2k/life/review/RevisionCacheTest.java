package com.ease2k.life.review;

import com.ease2k.life.review.mapper.ReviewUserMapper;
import com.ease2k.life.review.service.ReviewUserService;
import com.ease2k.life.user.mapper.UserMapper;
import com.ease2k.life.user.service.PlatformSessionService;
import com.ease2k.life.user.utils.LoginKeys;
import com.ease2k.life.user.utils.UserHolder;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 版本热读、提交时序与并发回填资格。
 */
class RevisionCacheTest {
    private final UserMapper users = mock();
    private final StringRedisTemplate redis = mock();
    private final ValueOperations<String, String> values = mock();
    private final PlatformSessionService sessions = new PlatformSessionService(redis, users);
    private static final String KEY = LoginKeys.USER_REVISION_KEY + 7;
    private static final String TOKEN = LoginKeys.LOGIN_USER_KEY + "demo";

    /**
     * 模拟签发版本为 1 的令牌。
     */
    @BeforeEach
    void setup() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(TOKEN)).thenReturn("{\"id\":7,\"reviewRevision\":1}");
        when(redis.expire(TOKEN, LoginKeys.LOGIN_USER_TTL)).thenReturn(true);
    }

    /**
     * 模拟请求结束清理线程身份。
     */
    @AfterEach
    void clear() {
        UserHolder.removeUser();
    }

    /**
     * 未记录版本的旧点评令牌只匹配初始版本，不能用作点餐父登录。
     */
    @Test
    void legacySession() {
        when(values.get(TOKEN)).thenReturn("{\"id\":7,\"nickName\":\"旧用户\",\"icon\":null}");
        when(values.get(KEY)).thenReturn("0");
        assertThat(sessions.isParentActive(TOKEN)).isFalse();
        sessions.restore("demo");
        assertThat(UserHolder.getUser().getNickName()).isEqualTo("旧用户");
        verify(redis).expire(TOKEN, LoginKeys.LOGIN_USER_TTL);
    }

    /**
     * 正常、封禁与过期版本命中均不查库，仅有效版本续期。
     */
    @Test
    void hits() {
        when(values.get(KEY)).thenReturn("1", "BANNED", "2");
        sessions.restore("demo");
        assertThat(UserHolder.getUser()).isNotNull();
        UserHolder.removeUser();
        sessions.restore("demo");
        sessions.restore("demo");
        assertThat(UserHolder.getUser()).isNull();
        verifyNoInteractions(users);
        verify(redis).expire(TOKEN, LoginKeys.LOGIN_USER_TTL);
    }

    /**
     * 回填时占位已被写事务清除，必须复查主库，不得恢复旧身份。
     */
    @Test
    void revokedDuringLoad() {
        when(values.setIfAbsent(eq(KEY), anyString(), eq(LoginKeys.USER_REVISION_TTL))).thenReturn(true);
        when(users.activeRevision(7)).thenReturn(1L, 2L);
        when(redis.execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(KEY)),
                startsWith("loading:"), eq("1"), eq("30"))).thenReturn(0L);
        sessions.restore("demo");
        verify(users, times(2)).activeRevision(7);
        verify(redis, never()).expire(TOKEN, LoginKeys.LOGIN_USER_TTL);
    }

    /**
     * 缺失时回填封禁标记，缓存故障则回源主库。
     */
    @Test
    void missAndFailure() {
        when(values.get(KEY)).thenReturn(null).thenThrow(IllegalStateException.class);
        when(values.setIfAbsent(eq(KEY), anyString(), eq(LoginKeys.USER_REVISION_TTL))).thenReturn(true);
        when(users.activeRevision(7)).thenReturn(null, 1L);
        when(redis.execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(KEY)),
                startsWith("loading:"), eq("BANNED"), eq("30"))).thenReturn(1L);
        sessions.restore("demo");
        assertThat(UserHolder.getUser()).isNull();
        sessions.restore("demo");
        assertThat(UserHolder.getUser()).isNotNull();
        verify(users, times(2)).activeRevision(7);
    }

    /**
     * 封禁和解封注册提交回调，模拟回滚时不得触碰缓存。
     */
    @Test
    void commitOnly() {
        var mapper = mock(ReviewUserMapper.class);
        var service = new ReviewUserService(mapper, sessions);
        when(mapper.change(eq(7L), eq(1L), anyBoolean())).thenReturn(1);
        for (boolean commit : List.of(false, true)) {
            TransactionSynchronizationManager.initSynchronization();
            TransactionSynchronizationManager.setActualTransactionActive(true);
            try {
                service.change(7, 3, new ReviewUserService.Change(1L, commit, "审核"));
                verify(redis, never()).delete(KEY);
                var callback = TransactionSynchronizationManager.getSynchronizations().getFirst();
                if (commit) callback.afterCommit();
                else callback.afterCompletion(org.springframework.transaction.support.TransactionSynchronization.STATUS_ROLLED_BACK);
            } finally {
                TransactionSynchronizationManager.clear();
            }
        }
        verify(redis).delete(KEY);
    }
}
