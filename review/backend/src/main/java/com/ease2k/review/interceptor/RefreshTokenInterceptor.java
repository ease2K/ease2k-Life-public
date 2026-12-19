package com.ease2k.review.interceptor;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.ease2k.review.dto.UserDTO;
import com.ease2k.review.utils.RedisConstants;
import com.ease2k.review.utils.UserHolder;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 登录状态恢复与令牌续期拦截器
 */
@RequiredArgsConstructor
public class RefreshTokenInterceptor implements HandlerInterceptor {

    private final StringRedisTemplate stringRedisTemplate;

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
                && !method.getBeanType().getPackageName().startsWith("com.ease2k.review.")) {
            return true;
        }
        String token = request.getHeader("authorization");
        if (StrUtil.isBlank(token)) {
            return true;
        }
        try {
            restore(token);
        } catch (DataAccessException ex) {
            // 分类查询公开且与身份无关，Redis 断连时允许继续走数据库距离查询。
            if (!"GET".equals(request.getMethod()) || !"/shop/of/type".equals(request.getServletPath())) {
                throw ex;
            }
        }
        return true;
    }

    /**
     * 仅在成功续期后恢复登录态
     * @param token 当前请求的令牌
     */
    private void restore(String token) {
        String key = RedisConstants.LOGIN_USER_KEY + token;
        String json = stringRedisTemplate.opsForValue().get(key);
        if (StrUtil.isNotBlank(json)) {
            UserDTO user = JSONUtil.toBean(json, UserDTO.class);
            // 按登录时的有效期续期，令牌已过期或注销时不恢复用户。
            if (user.getId() != null && Boolean.TRUE.equals(
                    stringRedisTemplate.expire(key, RedisConstants.LOGIN_USER_TTL))) {
                UserHolder.saveUser(user);
            }
        }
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
