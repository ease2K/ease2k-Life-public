package com.ease2k.life.review.utils;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 带逻辑过期时间的缓存数据
 */
@Data
public class RedisData {
    // 缓存逻辑过期时间
    private LocalDateTime expireTime;
    // 业务数据
    private Object data;
}
