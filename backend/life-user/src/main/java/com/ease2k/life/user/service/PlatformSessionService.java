package com.ease2k.life.user.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.util.StringUtils;
import com.ease2k.life.user.constant.LoginMessageConstant;
import com.ease2k.life.user.exception.LoginException;
import com.ease2k.life.user.mapper.UserMapper;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.user.entity.User;
import com.ease2k.life.user.utils.LoginKeys;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.UUID;

/**
 * 管理平台登录令牌，保持 Redis 中的用户摘要与续期规则兼容。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PlatformSessionService {
    private final StringRedisTemplate stringRedisTemplate;
    private final UserMapper users;
    // 点餐鉴权严格解析父登录，避免重复字段或尾随数据产生歧义。
    private static final JsonMapper SESSION_JSON = JsonMapper.builder()
            .changeDefaultPropertyInclusion(v -> v.withValueInclusion(JsonInclude.Include.NON_NULL))
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    // 仅占位者可回填，提交后删除版本键同时撤销尚在查库的旧读者资格。
    private static final String BANNED = "BANNED";
    private static final RedisScript<Long> PUBLISH = RedisScript.of("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            redis.call('SET', KEYS[1], ARGV[2], 'EX', ARGV[3])
            return 1
            """, Long.class);

    /**
     * 版本缓存只为恢复令牌服务，封禁或不存在均不得续期。
     * @param id 用户编号
     * @return 当前有效版本，无权限时为空
     */
    private Long revision(long id) {
        // 事务快照可能早于失效操作，不参与共享缓存回填。
        if (TransactionSynchronizationManager.isActualTransactionActive()) return users.activeRevision(id);
        String key = LoginKeys.USER_REVISION_KEY + id;
        String owner;
        boolean claimed;
        try {
            var values = stringRedisTemplate.opsForValue();
            String cached = values.get(key);
            if (BANNED.equals(cached)) return null;
            if (cached != null && !cached.startsWith("loading:")) return Long.valueOf(cached);
            owner = "loading:" + UUID.randomUUID();
            claimed = cached == null && Boolean.TRUE.equals(values.setIfAbsent(key, owner, LoginKeys.USER_REVISION_TTL));
        } catch (RuntimeException failure) {
            log.warn("读取点评版本缓存失败，异常类型 {}", failure.getClass().getSimpleName());
            return users.activeRevision(id);
        }
        Long revision = users.activeRevision(id);
        if (!claimed) return revision;
        try {
            Long published = stringRedisTemplate.execute(PUBLISH, List.of(key), owner,
                    revision == null ? BANNED : revision.toString(), Long.toString(LoginKeys.USER_REVISION_TTL.toSeconds()));
            if (Long.valueOf(1).equals(published)) return revision;
        } catch (RuntimeException failure) {
            log.warn("回填点评版本失败，异常类型 {}", failure.getClass().getSimpleName());
        }
        // 查询期间可能发生封禁或改密，重新确认主库版本。
        return users.activeRevision(id);
    }

    /**
     * 只有写事务提交后才撤销缓存，回滚保留原版本。
     * @param userId 变更账号编号
     */
    public void evictRevision(long userId) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                /**
                 * 提交后其他连接才能读到新版本。
                 */
                @Override
                public void afterCommit() {
                    deleteRevision(userId);
                }
            });
        } else {
            deleteRevision(userId);
        }
    }

    /**
     * 删除失败不改变已提交的业务结果，依赖短有效期兜底。
     * @param userId 用户编号
     */
    private void deleteRevision(long userId) {
        try {
            stringRedisTemplate.delete(LoginKeys.USER_REVISION_KEY + userId);
        } catch (RuntimeException failure) {
            log.warn("清理点评版本缓存失败，异常类型 {}", failure.getClass().getSimpleName());
        }
    }

    /**
     * 两种登录方式共用相同的令牌和用户摘要
     * @param user 已通过验证的用户
     * @return 登录令牌
     * @throws LoginException 点评账号已封禁或不存在
     */
    public String createSession(User user) {
        Long revision = users.activeRevision(user.getId());
        if (revision == null) throw new LoginException(LoginMessageConstant.BANNED);
        UserDTO userDTO = new UserDTO();
        userDTO.setId(user.getId());
        userDTO.setNickName(user.getNickName());
        userDTO.setIcon(user.getIcon());
        String token = UUID.randomUUID().toString().replace("-", "");
        var payload = SESSION_JSON.valueToTree(userDTO).asObject();
        payload.put("reviewRevision", revision);
        stringRedisTemplate.opsForValue().set(
                LoginKeys.LOGIN_USER_KEY + token, SESSION_JSON.writeValueAsString(payload),
                LoginKeys.LOGIN_USER_TTL);
        return token;
    }

    /**
     * 点餐请求只核对父登录与账号版本，不续期父键，也不写入点评用户上下文。
     * @param parentKey 点餐子键保存的完整平台登录键
     * @return 父登录存在且版本仍有效时为真
     */
    public boolean isParentActive(String parentKey) {
        if (parentKey == null || !parentKey.startsWith(LoginKeys.LOGIN_USER_KEY)
                || parentKey.substring(LoginKeys.LOGIN_USER_KEY.length()).isBlank()) {
            return false;
        }
        String json = stringRedisTemplate.opsForValue().get(parentKey);
        if (!StringUtils.hasText(json)) return false;
        JsonNode payload;
        try {
            payload = SESSION_JSON.readTree(json);
        } catch (JacksonException invalidPayload) {
            return false;
        }
        // 初始版本 0 合法，缺失、越界或小数均不能转换为有效版本。
        JsonNode id = payload.path("id");
        JsonNode version = payload.path("reviewRevision");
        if (!id.isIntegralNumber() || !id.canConvertToLong() || id.longValue() <= 0
                || !version.isIntegralNumber() || !version.canConvertToLong() || version.longValue() < 0) {
            return false;
        }
        return Long.valueOf(version.longValue()).equals(revision(id.longValue()));
    }

    /**
     * 仅在成功续期后恢复登录态
     * @param token 当前请求的令牌
     */
    public void restore(String token) {
        String key = LoginKeys.LOGIN_USER_KEY + token;
        String json = stringRedisTemplate.opsForValue().get(key);
        if (StringUtils.hasText(json)) {
            JsonNode payload;
            UserDTO user;
            try {
                payload = SESSION_JSON.readTree(json);
                if (!payload.isObject()) return;
                user = SESSION_JSON.treeToValue(payload, UserDTO.class);
            } catch (JacksonException invalidPayload) {
                return;
            }
            // 旧令牌没有版本字段时按初始版本处理，损坏的版本不得降级为零。
            JsonNode version = payload.path("reviewRevision");
            if (!version.isMissingNode() && (!version.isIntegralNumber() || !version.canConvertToLong()
                    || version.longValue() < 0)) return;
            // 封禁、解封与改密均递增版本。旧的点评令牌不再续期，不删除点餐会话依赖的父键。
            if (user.getId() == null || !Long.valueOf(version.asLong(0L)).equals(revision(user.getId()))) {
                return;
            }
            // 按登录时的有效期续期，令牌已过期或注销时不恢复用户。
            if (Boolean.TRUE.equals(
                    stringRedisTemplate.expire(key, LoginKeys.LOGIN_USER_TTL))) {
                UserHolder.saveUser(user);
            }
        }
    }

    /**
     * 仅移除本次登录的令牌，保留其他设备的登录状态
     * @param token 当前登录令牌
     */
    public void logout(String token) {
        stringRedisTemplate.delete(LoginKeys.LOGIN_USER_KEY + token);
    }
}
