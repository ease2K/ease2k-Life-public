package com.ease2k.life.review.interceptor;

import com.ease2k.life.common.web.ControllerPackages;
import com.ease2k.life.user.utils.UserHolder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

/**
 * 登录校验拦截器
 */
public class LoginInterceptor implements HandlerInterceptor {

    /**
     * 只认可 MVC 已匹配的商品图片资源映射，避免按路径前缀放行同名业务接口。
     * @param request 当前请求
     * @param handler 已匹配的处理器
     * @return 是否读取外卖公开图片
     */
    static boolean publicImage(HttpServletRequest request, Object handler) {
        return handler instanceof ResourceHttpRequestHandler
                && "/uploads/**".equals(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE))
                && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()));
    }

    /**
     * 放行公开商品图片和预检请求，受保护接口缺少登录用户时返回 401
     * @param request 当前请求
     * @param response 当前响应
     * @param handler 目标处理器
     * @return 是否继续处理请求
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 只在点评控制器恢复和校验身份，避免与外卖顾客、商家及静态资源混用。
        if (handler instanceof HandlerMethod method
                && !ControllerPackages.REVIEW_ENDPOINTS.contains(method.getBeanType().getPackageName())) {
            return true;
        }
        if (publicImage(request, handler) || "OPTIONS".equals(request.getMethod()) || UserHolder.getUser() != null) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return false;
    }
}
