package com.ease2k.life.server;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 仅在运维配置中关联同步请求与业务日志，不采集原始地址、请求体、凭据或用户编号。
 */
@Component
@Profile("ops")
public class RequestLogFilter extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(RequestLogFilter.class);

    /**
     * 由服务端生成编号，防止外部输入污染日志。处理器名称只取自 MVC 映射。
     * @param request 当前请求
     * @param response 返回请求编号的响应
     * @param chain 后续过滤器
     * @throws ServletException 请求分发失败
     * @throws IOException 读写请求或响应失败
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String previous = MDC.get("requestId");
        String id = UUID.randomUUID().toString();
        long start = System.nanoTime();
        boolean returned = false;
        response.setHeader("X-Request-Id", id);
        MDC.put("requestId", id);
        try {
            chain.doFilter(request, response);
            returned = true;
        } finally {
            try {
                Object handler = request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE);
                if (handler instanceof HandlerMethod method && !request.isAsyncStarted()) {
                    LOG.info("handler={}.{} status={} elapsedMs={}", method.getBeanType().getSimpleName(),
                            method.getMethod().getName(), returned ? response.getStatus() : 500,
                            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
                }
            } finally {
                // 容器线程会复用，异常退出也必须恢复原上下文。
                if (previous == null) MDC.remove("requestId");
                else MDC.put("requestId", previous);
            }
        }
    }
}
