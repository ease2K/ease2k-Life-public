package com.ease2k.life.takeout.controller.user;

import com.ease2k.life.takeout.constant.JwtClaimsConstant;
import com.ease2k.life.takeout.properties.JwtProperties;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.takeout.service.H5SessionService;
import com.ease2k.life.takeout.utils.JwtUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * 管理 H5 访客会话与顾客退出。
 */
@RestController
@RequestMapping("/user/user")
@Tag(name = "C端用户接口", description = "C端用户接口")
@RequiredArgsConstructor
public class UserController {

    private static final String GUEST_COOKIE = "ease2k_h5_guest";
    private static final String GUEST_PATH = "/user/user/h5/guest";
    private static final Duration GUEST_COOKIE_LIFETIME = Duration.ofDays(90);

    private final JwtProperties jwtProperties;

    private final H5SessionService h5SessionService;

    /**
     * 完成已鉴权的退出请求，客户端随后清理当前会话。
     * @param response 禁止缓存退出结果的响应
     * @return 退出结果
     */
    @PostMapping("/logout")
    @Operation(summary = "用户退出登录", description = "校验用户令牌，客户端随后清除当前登录会话")
    public Result<Void> logout(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return Result.success();
    }

    /**
     * 恢复或创建访客，凭据仅通过受限 Cookie 返回。
     * @param credential 已有访客凭据
     * @param body 访客创建选项
     * @param request 提供限流地址的请求
     * @param response 写入访客凭据的响应
     * @return 访客登录结果，仅查询且未命中时无数据
     */
    @PostMapping("/h5/guest")
    @Operation(summary = "创建或恢复 H5 访客会话")
    public Result<H5GuestLogin> guestH5Session(@CookieValue(value = GUEST_COOKIE, required = false) String credential,
                                               @RequestBody H5GuestRequest body,
                                               HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        H5SessionService.GuestSession session = h5SessionService.guest(credential, body.create(), request.getRemoteAddr());
        if (session == null) {
            return Result.success();
        }
        String token = issueToken(session.userId());
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(GUEST_COOKIE, session.credential())
                .httpOnly(true)
                .secure(true)
                .sameSite("Lax")
                .path(GUEST_PATH)
                .maxAge(GUEST_COOKIE_LIFETIME)
                .build().toString());
        return Result.success(new H5GuestLogin(session.userId(), token, session.created()));
    }

    /**
     * 签发访客接口令牌。
     * @param userId 访客编号
     * @return 顾客 JWT
     */
    private String issueToken(Long userId) {
        Map<String, Object> claims = new HashMap<>();
        claims.put(JwtClaimsConstant.USER_ID, userId);
        return JwtUtil.createJWT(jwtProperties.getUserSecretKey(), jwtProperties.getUserTtl(), claims);
    }

    /**
     * 指定本次访客请求是否允许写入新账号。
     * @param create 是否允许创建
     */
    public record H5GuestRequest(boolean create) {
    }

    /**
     * 向网页返回访客身份和短期令牌。
     * @param id 顾客编号
     * @param token 顾客令牌
     * @param created 是否为本次新建
     */
    public record H5GuestLogin(Long id, String token, boolean created) {
    }
}
