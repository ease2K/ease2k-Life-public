package com.ease2k.life.server;

import com.ease2k.life.common.web.ControllerPackages;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.controller.user.UserController;
import com.ease2k.life.takeout.interceptor.JwtTokenUserInterceptor;
import com.ease2k.life.user.CustomerSessionService;
import com.ease2k.life.takeout.properties.JwtProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.util.WebUtils;

/**
 * 仅在单体的顾客接口接受 Life 会话，独立访客继续走 JWT。
 */
@Primary
@Component
public class LifeCustomerInterceptor extends JwtTokenUserInterceptor {
    private final CustomerSessionService sessions;
    private final String header;

    /**
     * 复用外卖顾客请求头和原有的请求结束清理。
     * @param properties 外卖认证配置
     * @param sessions 用户中心点餐会话
     */
    public LifeCustomerInterceptor(JwtProperties properties, CustomerSessionService sessions) {
        super(properties);
        this.sessions = sessions;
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
                || !ControllerPackages.CUSTOMER_ENDPOINTS.contains(method.getBeanType().getPackageName())) {
            return super.preHandle(request, response, handler);
        }
        // 账号接口只允许 Life 会话退出当前点餐，避免误删其他会话。
        boolean account = method.getBeanType() == UserController.class;
        if (account && !method.getMethod().getName().equals("logout")) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            return false;
        }
        var cookie = WebUtils.getCookie(request, LifeCustomerService.COOKIE);
        var customer = sessions.authenticate(auth.substring(5), cookie == null ? null : cookie.getValue(), account);
        if (customer.isPresent()) {
            BaseContext.setCurrentId(customer.getAsLong());
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return false;
    }
}
