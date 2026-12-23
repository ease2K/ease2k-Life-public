package com.ease2k.life.server;

import jakarta.servlet.ServletException;
import java.io.IOException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 模拟复用同一容器线程的两个请求，验证日志上下文边界。
 */
class RequestLogFilterTest {
    /**
     * 首次请求抛异常后恢复外层编号，下一次请求不接受客户端伪造的编号。
     * @throws IOException 模拟响应写入失败
     * @throws ServletException 模拟分发失败
     */
    @Test
    void restoresContextAfterFailureAndSuccess() throws IOException, ServletException {
        var filter = new RequestLogFilter();
        var first = new MockHttpServletResponse();
        var second = new MockHttpServletResponse();
        MDC.put("requestId", "outer");
        try {
            assertThatThrownBy(() -> filter.doFilter(new MockHttpServletRequest(), first, (request, response) -> {
                assertThat(MDC.get("requestId")).isEqualTo(first.getHeader("X-Request-Id"));
                throw new ServletException("模拟分发失败");
            })).isInstanceOf(ServletException.class);
            assertThat(MDC.get("requestId")).isEqualTo("outer");
        } finally {
            MDC.remove("requestId");
        }
        var next = new MockHttpServletRequest();
        next.addHeader("X-Request-Id", "client");
        filter.doFilter(next, second, (request, response) -> {
            String id = second.getHeader("X-Request-Id");
            assertThat(UUID.fromString(id).toString()).isEqualTo(id).isNotEqualTo(first.getHeader("X-Request-Id"));
            assertThat(MDC.get("requestId")).isEqualTo(id);
        });
        assertThat(MDC.get("requestId")).isNull();
    }
}
