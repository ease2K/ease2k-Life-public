package com.ease2k.life.review.cache;

/**
 * 冷启动统一互斥加载，策略决定已有数据过期后的读取方式
 */
public enum CacheStrategy {
    MUTEX,          // 到期后等待重建
    LOGICAL_EXPIRE  // 宽限期内返回旧值并异步刷新
}
