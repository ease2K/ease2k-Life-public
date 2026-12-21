package com.ease2k.life.common.cache;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 分散批量写入后的缓存过期时间，保留各模块原有的时间粒度。
 */
public final class CacheTtl {
    /**
     * 工具类不允许实例化。
     */
    private CacheTtl() {}

    /**
     * 每次写入在闭区间内取样，使用 long 计算上界以容纳最大整数。
     * @param min 最短时长
     * @param max 最长时长，含端点
     * @param unit 取样粒度，使用秒或毫秒
     * @return 本次写入的过期时长
     * @throws IllegalArgumentException 上界低于下界
     */
    public static Duration between(int min, int max, ChronoUnit unit) {
        return Duration.of(ThreadLocalRandom.current().nextLong(min, (long) max + 1), unit);
    }
}
