package com.ease2k.life.user;

import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 将平台账号映射到外卖库的稳定顾客主键，不合并访客或改写历史订单。
 */
@Service
@RequiredArgsConstructor
public class CustomerIdentityService {
    // 领券记录按同一前缀关联平台用户，保留原有索引与联表锁定方式。
    public static final String OPENID_PREFIX = "life:";
    private final JdbcTemplate takeout;

    /**
     * 并发首次进入由 openid 唯一索引仲裁，后续重试只同步昵称。
     * @param userId 平台用户编号
     * @param nickname 当前昵称
     * @return 外卖顾客编号
     */
    public long resolve(long userId, String nickname) {
        String identity = OPENID_PREFIX + userId;
        takeout.update("INSERT INTO user(openid, name, create_time) VALUES (?, ?, NOW()) "
                + "ON DUPLICATE KEY UPDATE name = ?", identity, nickname, nickname);
        return Objects.requireNonNull(takeout.queryForObject("SELECT id FROM user WHERE openid = ?", Long.class, identity));
    }
}
