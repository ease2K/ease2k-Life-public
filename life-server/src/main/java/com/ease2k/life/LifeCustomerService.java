package com.ease2k.life;

import com.ease2k.life.user.CustomerIdentityService;
import com.ease2k.life.user.CustomerSessionService;
import com.ease2k.review.service.TakeoutAccess;
import com.ease2k.review.service.TakeoutService;
import com.ease2k.review.utils.LoginKeys;
import com.ease2k.review.utils.UserHolder;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 以点评账户为主身份，外卖库保留自己的顾客主键和订单归属。
 */
@Service
@RequiredArgsConstructor
public class LifeCustomerService implements TakeoutAccess {
    static final String COOKIE = "life_customer";
    private final JdbcTemplate takeout;
    private final CustomerIdentityService identities;
    private final CustomerSessionService sessions;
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
        long id = identities.resolve(user.getId(), user.getNickName());
        var session = sessions.issue(id, token);
        // 浏览器凭据仅发给顾客接口，跳转地址只携带标签页标识。
        response.addHeader("Set-Cookie", ResponseCookie.from(COOKIE, session.proof()).httpOnly(true)
                .secure(home.startsWith("https://")).sameSite("Strict").path("/user")
                .maxAge(LoginKeys.LOGIN_USER_TTL).build().toString());
        return home + "#/pages/" + (orders ? "orders" : "index") + "/index?life=" + session.selector() + (shopId == 25 ? "" : "&shopId=" + shopId);
    }
}
