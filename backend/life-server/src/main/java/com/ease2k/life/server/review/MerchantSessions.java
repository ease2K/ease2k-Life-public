package com.ease2k.life.server.review;

import at.favre.lib.crypto.bcrypt.BCrypt;
import com.ease2k.life.merchant.MerchantBusinessAccess;
import com.ease2k.life.takeout.constant.JwtClaimsConstant;
import com.ease2k.life.takeout.properties.JwtProperties;
import com.ease2k.life.takeout.utils.JwtUtil;
import com.ease2k.life.takeout.vo.EmployeeLoginVO;
import java.util.HashMap;
import java.util.concurrent.TimeUnit;
import com.ease2k.life.merchant.exception.MerchantRegistrationException;
import com.ease2k.life.merchant.MerchantRegistrationService;
import com.ease2k.life.takeout.authorization.EmployeePasswords;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import static com.ease2k.life.merchant.constant.MerchantRegistrationMessageConstant.*;

/**
 * 独立商家会话只识别专用令牌，不复用顾客身份或外卖员工权限。
 */
@Component
@RequiredArgsConstructor
public class MerchantSessions implements HandlerInterceptor, WebMvcConfigurer {
    private final StringRedisTemplate redis;
    private final MerchantRegistrationService accounts;
    private final MerchantBusinessAccess business;
    private final JwtProperties jwt;
    private static final String SESSION = "life:merchant:session:";
    // 原子设置计数与过期，避免并发登录绕过限制或留下永久锁。
    private static final DefaultRedisScript<Long> WINDOW = new DefaultRedisScript<>(
            "local n=redis.call('incr',KEYS[1]); if n==1 then redis.call('expire',KEYS[1],60) end; return n",
            Long.class);

    /**
     * 仅注册与登录可匿名访问。
     * @param registry 拦截器注册表
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/merchant-api/**")
                .excludePathPatterns("/merchant-api/register", "/merchant-api/login");
    }

    /**
     * 在进入控制器前绑定账号，私有资料禁止缓存。
     * @param request 商家请求
     * @param response 登录过期时返回未认证
     * @param handler 已匹配的处理器
     * @return 是否允许访问
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        response.setHeader("Cache-Control", "no-store");
        String token = request.getHeader("X-Merchant-Token");
        String id = token != null && token.matches("[0-9a-f-]{36}") ? redis.opsForValue().get(SESSION + token) : null;
        if (id == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return false;
        }
        request.setAttribute("merchantAccount", Long.valueOf(id));
        return true;
    }

    /**
     * 登录名按数据库的不区分大小写规则计数，注册另做来源限流。
     * @param key 限流维度
     * @param max 每分钟上限
     * @throws MerchantRegistrationException 请求过于频繁
     */
    public void limit(String key, int max) {
        // 窗口脚本返回本次请求计入后的次数，达到上限时仍允许通过。
        long count = redis.execute(WINDOW, List.of("life:merchant:limit:" + key));
        if (count > max) throw new MerchantRegistrationException(LIMIT);
    }

    /**
     * 注册或验证通过后签发八小时令牌。手机号只作联系资料。
     * @param username 登录名
     * @param password 明文仅用于本次验证
     * @param phone 注册联系电话
     * @param register 是否首次注册
     * @param remote 请求来源
     * @return 随机不透明令牌
     * @throws MerchantRegistrationException 格式错误、账号重复、登录失败或限流
     */
    public String authenticate(String username, String password, String phone, boolean register, String remote) {
        limit((register ? "register:" : "login:") + remote, register ? 15 : 60);
        if (username == null || !username.matches("[A-Za-z][A-Za-z0-9_]{3,19}") || "admin".equalsIgnoreCase(username)
                || password == null || !password.matches("[!-~]{10,64}")
                || !EmployeePasswords.hasRequiredPasswordCharacters(password)) {
            throw new MerchantRegistrationException(register ? INVALID : LOGIN);
        }
        long id;
        if (register) {
            if (phone == null || !phone.matches("1[3-9][0-9]{9}")) throw new MerchantRegistrationException(INVALID);
            id = accounts.register(username, EmployeePasswords.hashPassword(password.getBytes(StandardCharsets.US_ASCII)), phone);
        } else {
            limit("account:" + username.toLowerCase(Locale.ROOT), 8);
            id = accounts.login(username, hash -> BCrypt.verifyer().verify(password.toCharArray(), hash).verified);
        }
        String token = UUID.randomUUID().toString();
        redis.opsForValue().set(SESSION + token, Long.toString(id), Duration.ofHours(8));
        return token;
    }

    /**
     * 派生令牌不超过原会话剩余时间，锁定岗位取版本后再确认原会话仍有效。
     * @param account 已认证商家
     * @param token 当前商家令牌
     * @param remote 登录来源
     * @return 使用既有权限和会话版本校验的外卖会话
     * @throws MerchantRegistrationException 归属或经营资格无效、会话过期
     */
    public EmployeeLoginVO enter(long account, String token, String remote) {
        var owner = business.identity(account);
        var grant = business.grant(owner, remote);
        Long remaining = redis.getExpire(SESSION + token, TimeUnit.MILLISECONDS);
        if (remaining == null || remaining <= 0) throw new MerchantRegistrationException(EXPIRED);
        // 当前 JWT 库会向声明集合写入过期时间，需使用可变集合。
        var claims = new HashMap<String, Object>();
        claims.put(JwtClaimsConstant.EMP_ID, grant.employee());
        claims.put("credentialVersion", grant.version());
        String access = JwtUtil.createJWT(jwt.getAdminSecretKey(), Math.min(remaining, jwt.getAdminTtl()), claims);
        return EmployeeLoginVO.builder().id(grant.employee()).userName(owner.username()).name(owner.username())
                .token(access).build();
    }

    /**
     * 注销当前商家会话，并使已签发的经营令牌失效。
     * @param account 已认证商家
     * @param token 当前商家令牌
     */
    public void logout(long account, String token) {
        redis.delete(SESSION + token);
        business.revoke(account);
    }
}
