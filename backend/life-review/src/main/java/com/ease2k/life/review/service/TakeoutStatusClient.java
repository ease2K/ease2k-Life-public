package com.ease2k.life.review.service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * 只读取 Takeout 公开状态，不转发 Review 的用户凭据，不跟随重定向
 */
@Component
@RequiredArgsConstructor
public class TakeoutStatusClient implements ShopStatusReader {
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();

    /**
     * 未开通、营业、打烊和上游状态不可用
     */
    public enum Status {
        DISABLED, OPEN, CLOSED, UNKNOWN
    }

    /**
     * 仅接受成功响应中的整数 0 和 1，避免超时、错误响应被误判为打烊
     * @param endpoint 后端配置的营业状态接口
     * @return 当前营业状态，无法确认时返回 UNKNOWN
     */
    @Override
    public Status read(URI endpoint) {
        var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(2))
                .header("Accept", "application/json").header("Cache-Control", "no-cache").GET().build();
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) return Status.UNKNOWN;
            JsonNode result = mapper.readTree(response.body());
            if (result == null || !result.path("code").isInt() || result.path("code").intValue() != 1) {
                return Status.UNKNOWN;
            }
            JsonNode data = result.path("data");
            if (!data.isInt()) return Status.UNKNOWN;
            return switch (data.intValue()) {
                case 1 -> Status.OPEN;
                case 0 -> Status.CLOSED;
                default -> Status.UNKNOWN;
            };
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Status.UNKNOWN;
        } catch (IOException | JacksonException e) {
            // Jackson 3 解析错误已独立于 I/O 异常，二者都不能视为打烊。
            return Status.UNKNOWN;
        }
    }
}
