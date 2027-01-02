package com.ease2k.life.takeout.utils;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 外部 HTTP 请求构造失败时保留异常链。
 */
class ExternalExceptionHandlingTest {

    /**
     * 使用非法 URI 验证三种请求都保留原始原因。
     */
    @Test
    void retainsTheOriginalCauseWhenARequestCannotBeCreated() {
        assertThatThrownBy(() -> HttpClientUtil.doGet("http://[", null))
                .isInstanceOf(IOException.class).hasCauseInstanceOf(URISyntaxException.class);
        assertThatThrownBy(() -> HttpClientUtil.doPost("http://[", null))
                .isInstanceOf(IllegalArgumentException.class).hasCauseInstanceOf(URISyntaxException.class);
        assertThatThrownBy(() -> HttpClientUtil.doPost4Json("http://[", null))
                .isInstanceOf(IllegalArgumentException.class).hasCauseInstanceOf(URISyntaxException.class);
    }
}
