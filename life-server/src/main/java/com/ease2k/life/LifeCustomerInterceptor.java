package com.ease2k.life;

import com.ease2k.context.BaseContext;
import com.ease2k.controller.user.UserController;
import com.ease2k.interceptor.JwtTokenUserInterceptor;
import com.ease2k.properties.JwtProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.util.WebUtils;

/**
 * 仅在单体的顾客接口接受 Life 会话，已有微信、配对和访客继续走 JWT。
 */
@Primary
@Component
public class LifeCustomerInterceptor extends JwtTokenUserInterceptor {
    private final StringRedisTemplate redis;
    private final String header;

    /**
     * 复用外卖顾客请求头和原有的请求结束清理。
     * @param properties 外卖认证配置
     * @param redis 共享会话存储
     */
    public LifeCustomerInterceptor(JwtProperties properties, StringRedisTemplate redis) {
        super(properties);
        this.redis = redis;
        this.header = properties.getUserTokenName();
    }

    /**
     * 每次访问同时核对顾客会话和原登录，点评注销后立即拒绝后续请求。
     * @param request 当前请求
     * @param response 未登录返回 401
     * @param handler 目标控制器
     * @return 是否可继续执行
     * @throws Exception 原有顾客拦截器执行失败
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String auth = request.getHeader(header);
        if (auth == null || !auth.startsWith("life:") || !(handler instanceof HandlerMethod method)
                || !method.getBeanType().getPackageName().equals("com.ease2k.controller.user")) {
            return super.preHandle(request, response, handler);
        }
        // Life 身份不能为小程序配对发放独立于主会话的 JWT。
        boolean account = method.getBeanType() == UserController.class;
        if (account && !method.getMethod().getName().equals("logout")) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            return false;
        }
        var cookie = WebUtils.getCookie(request, LifeCustomerService.COOKIE);
        String selector = auth.substring(5);
        if (cookie != null && selector.matches("[1-9][0-9]{0,17}[.][a-f0-9-]{36}")
                && cookie.getValue().matches("[a-f0-9-]{36}")) {
            String key = LifeCustomerService.PREFIX + selector + ":" + cookie.getValue();
            String parent = redis.opsForValue().get(key);
            if (parent != null && Boolean.TRUE.equals(redis.hasKey(parent))) {
                if (account) redis.delete(key);
                BaseContext.setCurrentId(Long.valueOf(selector.substring(0, selector.indexOf('.'))));
                return true;
            }
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return false;
    }
}
