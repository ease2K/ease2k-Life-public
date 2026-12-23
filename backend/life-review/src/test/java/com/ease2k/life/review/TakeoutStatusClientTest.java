package com.ease2k.life.review;

import com.ease2k.life.review.service.TakeoutStatusClient;
import tools.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static com.ease2k.life.review.service.TakeoutStatusClient.Status.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * 独立 HTTP 服务模拟外卖端状态变化和错误响应
 */
class TakeoutStatusClientTest {
    /**
     * 同一地址连续切换营业状态，验证异常响应和断连不会沿用上次结果
     * @throws Exception 本地 HTTP 服务启动失败
     */
    @Test
    void readsFreshStatus() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var body = new AtomicReference<>("{\"code\":1,\"data\":1}");
        server.createContext("/user/shop/status", exchange -> {
            try (exchange) {
                byte[] bytes = body.get().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(body.get().equals("error") ? 503 : 200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        var client = new TakeoutStatusClient(new ObjectMapper());
        var endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/user/shop/status");
        server.start();
        try {
            assertThat(client.read(endpoint)).isEqualTo(OPEN);
            body.set("{\"code\":1,\"data\":0}");
            assertThat(client.read(endpoint)).isEqualTo(CLOSED);
            for (String invalid : new String[]{"error", "html", "{}", "{\"code\":0,\"data\":1}",
                    "{\"code\":1,\"data\":2}", "{\"code\":1,\"data\":\"1\"}"}) {
                body.set(invalid);
                assertThat(client.read(endpoint)).isEqualTo(UNKNOWN);
            }
        } finally {
            server.stop(0);
        }
        assertThat(client.read(endpoint)).isEqualTo(UNKNOWN);
    }
}
