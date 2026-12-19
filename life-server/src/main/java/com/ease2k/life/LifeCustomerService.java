package com.ease2k.life;

import com.ease2k.review.service.TakeoutAccess;
import com.ease2k.review.service.TakeoutService;
import com.ease2k.review.utils.RedisConstants;
import com.ease2k.review.utils.UserHolder;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;

/**
 * 以点评账户为主身份，外卖库保留自己的顾客主键和订单归属。
 */
@Service
@RequiredArgsConstructor
public class LifeCustomerService implements TakeoutAccess {
    static final String COOKIE = "life_customer";
    static final String PREFIX = "life:customer:";
    private final JdbcTemplate takeout;
    private final StringRedisTemplate redis;
    private final TakeoutService shop;

    /**
     * 仅在已配置外卖入口的部署展示订单链接。
     * @return 是否支持查看外卖订单
     */
    @Override
    public boolean enabled() {
        return shop.hasCustomerApp() && Boolean.TRUE.equals(takeout.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM life_merchant WHERE enabled=1)", Boolean.class));
    }

    /**
     * 按唯一标识创建或复用顾客，首次并发进入由外卖库唯一索引仲裁。
     * @param shopId 点餐商铺编号
     * @param home 已校验的顾客端地址
     * @param orders 是否进入历史订单
     * @param token 已认证的点评会话
     * @param response 写入仅限顾客接口的凭据
     * @return 带有非秘密会话标识的页面地址
     */
    @Override
    public String enter(long shopId, String home, boolean orders, String token, HttpServletResponse response) {
        var user = UserHolder.getUser();
        // 专用前缀与微信、访客隔离，不按昵称、手机号或数字主键合并其他账户。
        String identity = "life:" + user.getId();
        takeout.update("INSERT INTO user(openid, name, create_time) VALUES (?, ?, NOW()) "
                + "ON DUPLICATE KEY UPDATE name = ?", identity, user.getNickName(), user.getNickName());
        Long id = takeout.queryForObject("SELECT id FROM user WHERE openid = ?", Long.class, identity);

        // 标签页标识和浏览器凭据必须成对出现，换人后旧页面不能用新 Cookie 下单。
        String selector = id + "." + UUID.randomUUID();
        String proof = UUID.randomUUID().toString();
        redis.opsForValue().set(PREFIX + selector + ":" + proof, RedisConstants.LOGIN_USER_KEY + token,
                RedisConstants.LOGIN_USER_TTL);
        response.addHeader("Set-Cookie", ResponseCookie.from(COOKIE, proof).httpOnly(true)
                .secure(home.startsWith("https://")).sameSite("Strict").path("/user")
                .maxAge(RedisConstants.LOGIN_USER_TTL).build().toString());
        return home + "#/pages/" + (orders ? "orders" : "index") + "/index?life=" + selector + (shopId == 25 ? "" : "&shopId=" + shopId);
    }
}
