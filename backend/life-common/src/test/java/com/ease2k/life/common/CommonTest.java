package com.ease2k.life.common;

import com.ease2k.life.common.cache.CacheTtl;
import com.ease2k.life.common.context.ThreadContext;
import com.ease2k.life.common.page.PageRequest;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 仅使用 JDK 验证分页、缓存与同步上下文的边界。
 */
class CommonTest {
    /**
     * 点评非法页码回到首页，严格接口拒绝它，最大页码也不能产生负偏移。
     */
    @Test
    void pagination() {
        var first = new PageRequest(Integer.MIN_VALUE, 10);
        assertFalse(first.isValid(100));
        assertEquals(0L, first.offset());
        assertTrue(new PageRequest(1, 100).isValid(100));
        assertFalse(new PageRequest(1, 101).isValid(100));
        assertFalse(new PageRequest(1, 0).isValid(100));
        assertEquals(214748364600L, new PageRequest(Integer.MAX_VALUE, 100).offset());
    }

    /**
     * 模拟嵌套操作抛错，确认临时覆盖、清空和恢复不会串到下次调用。
     */
    @Test
    void restoreNestedContext() {
        var slot = new ThreadLocal<Long>();
        ThreadContext.within(slot, 2L, () -> {
            assertThrows(IllegalStateException.class, () -> ThreadContext.within(slot, 25L, () -> {
                assertEquals(25L, slot.get());
                throw new IllegalStateException();
            }));
            assertEquals(2L, slot.get());
            assertNull(ThreadContext.within(slot, null, slot::get));
            return slot.get();
        });
        assertNull(slot.get());
    }

    /**
     * 固定区间验证闭区间端点和计时单位，随机区间只断言合法范围。
     */
    @Test
    void cacheExpiry() {
        assertEquals(Duration.ofMillis(5), CacheTtl.between(5, 5, ChronoUnit.MILLIS));
        assertEquals(Duration.ofSeconds(Integer.MAX_VALUE),
                CacheTtl.between(Integer.MAX_VALUE, Integer.MAX_VALUE, ChronoUnit.SECONDS));
        var ttl = CacheTtl.between(45, 60, ChronoUnit.SECONDS);
        assertTrue(ttl.toSeconds() >= 45 && ttl.toSeconds() <= 60);
        assertEquals(0, ttl.getNano());
        assertThrows(IllegalArgumentException.class, () -> CacheTtl.between(2, 1, ChronoUnit.SECONDS));
    }
}
