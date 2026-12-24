package com.ease2k.life.review;

import com.ease2k.life.review.interceptor.LoginInterceptor;
import com.ease2k.life.review.interceptor.RefreshTokenInterceptor;
import com.ease2k.life.user.service.PlatformSessionService;
import com.ease2k.life.user.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.resource.ResourceHttpRequestHandler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * 模拟单体的图片资源映射，验证匿名读取和点评登录边界。
 */
class PublicImageTest {
    /**
     * 即使请求携带旧令牌，公开图片也不应恢复或续期点评会话。
     */
    @Test
    void publicImageDoesNotRefreshSession() {
        var redis = mock(StringRedisTemplate.class);
        var refresh = new RefreshTokenInterceptor(
                    new PlatformSessionService(redis, org.mockito.Mockito.mock(UserMapper.class)));
        var handler = new ResourceHttpRequestHandler();
        for (String method : new String[]{"GET", "HEAD"}) {
            var request = new MockHttpServletRequest(method, "/uploads/item.png");
            request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/uploads/**");
            request.addHeader("authorization", "expired");
            var response = new MockHttpServletResponse();
            assertThat(refresh.preHandle(request, response, handler)).isTrue();
            assertThat(new LoginInterceptor().preHandle(request, response, handler)).isTrue();
        }
        verifyNoInteractions(redis);
    }

    /**
     * 相同路径下的写请求、普通处理器和未匹配专用映射的资源仍需登录。
     */
    @Test
    void requiresMatchingResourceAndReadMethod() {
        var request = new MockHttpServletRequest("GET", "/uploads/item.png");
        var handler = new ResourceHttpRequestHandler();
        var login = new LoginInterceptor();
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/**");
        assertThat(login.preHandle(request, new MockHttpServletResponse(), handler)).isFalse();
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/uploads/**");
        assertThat(login.preHandle(request, new MockHttpServletResponse(), new Object())).isFalse();
        request.setMethod("POST");
        var response = new MockHttpServletResponse();
        assertThat(login.preHandle(request, response, handler)).isFalse();
        assertThat(response.getStatus()).isEqualTo(401);
    }
}
