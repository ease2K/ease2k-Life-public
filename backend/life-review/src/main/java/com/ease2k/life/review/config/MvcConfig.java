package com.ease2k.life.review.config;

import com.ease2k.life.review.interceptor.LoginInterceptor;
import com.ease2k.life.review.interceptor.RefreshTokenInterceptor;
import com.ease2k.life.user.service.PlatformSessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 登录状态恢复与访问权限拦截配置
 */
@Configuration
@RequiredArgsConstructor
public class MvcConfig implements WebMvcConfigurer {

    private final PlatformSessionService sessions;

    /**
     * 先恢复登录状态，再检查需要登录的业务接口
     * @param registry 拦截器注册表
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new RefreshTokenInterceptor(sessions)).order(0);
        // 商铺写入使用 /shop，只有带具体路径的商铺查询允许匿名访问。
        registry.addInterceptor(new LoginInterceptor())
                // 独立商家入口由单体的商家会话拦截器校验，不接受点评令牌。
                .excludePathPatterns("/merchant-api/**", "/uv", "/uv/shop/{id}", "/user/code", "/user/login", "/user/password", "/user/info/{id}",
                        "/shop/{id}", "/shop/{id}/order-reviews", "/shop/{id}/takeout/status", "/shop/of/type", "/shop/of/name", "/shop-type/list",
                        // 只放行检索、推荐和城市只读入口，个性化信号仍从恢复后的会话取得。
                        "/shop/of/cities", "/shop/of/search", "/shop/of/recommendations",
                        "/blog-comments/of/{blogId}", "/blog/hot", "/blog/{id}", "/blog/likes/{id}", "/voucher/list/{shopId}", "/voucher/delivery/shop/{id}", "/error")
                .order(1);
    }
}
