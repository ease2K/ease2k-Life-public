package com.ease2k.life.review.interceptor;

import org.springframework.util.StringUtils;
import com.ease2k.life.common.web.ControllerPackages;
import com.ease2k.life.user.service.PlatformSessionService;
import com.ease2k.life.user.utils.UserHolder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.dao.DataAccessException;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 登录状态恢复与令牌续期拦截器
 */
public class RefreshTokenInterceptor implements HandlerInterceptor {

    private final PlatformSessionService sessions;

    /**
     * 复用登录服务的令牌版本校验。
     * @param sessions 点评会话存储
     */
    public RefreshTokenInterceptor(PlatformSessionService sessions) {
        this.sessions = sessions;
    }

    /**
     * 公开接口也可以读取当前用户，缺少登录状态时交给后续拦截器判断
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
        // 图片读取不依赖点评会话，也不应延长登录有效期。
        if (LoginInterceptor.publicImage(request, handler)) {
            return true;
        }
        String token = request.getHeader("authorization");
        if (!StringUtils.hasText(token)) {
            return true;
        }
        try {
            sessions.restore(token);
        } catch (DataAccessException ex) {
            // 分类查询公开且与身份无关，Redis 断连时允许继续走数据库距离查询。
            if (!"GET".equals(request.getMethod()) || !"/shop/of/type".equals(request.getServletPath())) {
                throw ex;
            }
        }
        return true;
    }

    /**
     * 请求结束时清理线程中的用户信息
     * @param request 当前请求
     * @param response 当前响应
     * @param handler 目标处理器
     * @param ex 请求处理异常，正常完成时为 null
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        UserHolder.removeUser();
    }
}
