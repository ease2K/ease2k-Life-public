package com.ease2k.review.interceptor;

import com.ease2k.review.utils.UserHolder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 登录校验拦截器
 */
public class LoginInterceptor implements HandlerInterceptor {

    /**
     * 放行预检请求，受保护接口缺少登录用户时返回 401
     * @param request 当前请求
     * @param response 当前响应
     * @param handler 目标处理器
     * @return 是否继续处理请求
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 只在点评控制器恢复和校验身份，避免与外卖顾客、商家及静态资源混用。
        if (handler instanceof HandlerMethod method
                && !method.getBeanType().getPackageName().startsWith("com.ease2k.review.")) {
            return true;
        }
        if ("OPTIONS".equals(request.getMethod()) || UserHolder.getUser() != null) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return false;
    }
}
