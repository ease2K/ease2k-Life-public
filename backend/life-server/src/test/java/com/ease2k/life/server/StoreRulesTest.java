package com.ease2k.life.server;

import com.ease2k.life.server.exception.CheckoutException;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

/**
 * 验证营业时段和地区的边界条件。
 */
class StoreRulesTest {
    /**
     * 跨夜时段包含开始、不含结束，全天配置覆盖午夜。
     */
    @Test
    void hours() {
        var night = new StoreRules(1L, 0, 0, 0, "22:00", "03:00", "");
        assertThat(night.includes(LocalTime.of(22, 0))).isTrue();
        assertThat(night.includes(LocalTime.MIDNIGHT)).isTrue();
        assertThat(night.includes(LocalTime.of(3, 0))).isFalse();
        assertThat(StoreRules.DEFAULT.includes(LocalTime.MIDNIGHT)).isTrue();
        assertThat(StoreRules.DEFAULT.includes(LocalTime.MAX)).isTrue();
    }

    /**
     * 老地址只可在不限区域的门店使用，区县编码不接受前缀匹配。
     */
    @Test
    void districts() {
        var rules = new StoreRules(0L, 0, 0, 0, "07:00", "20:00", "420111,420106");
        rules.validate();
        assertThat(rules.includes(LocalTime.NOON)).isTrue();
        assertThat(rules.includes(LocalTime.of(20, 0))).isFalse();
        assertThat(rules.delivers("420106")).isTrue();
        assertThat(rules.delivers("4201")).isFalse();
        assertThat(rules.delivers(null)).isFalse();
        assertThat(StoreRules.DEFAULT.delivers(null)).isTrue();
        assertThatThrownBy(() -> new StoreRules(0L, -1, 0, 0, "00:00", "00:00", "").validate())
                .isInstanceOf(CheckoutException.class);
        assertThatThrownBy(() -> new StoreRules(0L, 0, 0, 0, "24:00", "00:00", "").validate())
                .isInstanceOf(CheckoutException.class);
    }
}
