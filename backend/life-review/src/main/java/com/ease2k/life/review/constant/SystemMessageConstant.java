package com.ease2k.life.review.constant;

/**
 * 系统异常提示
 */
public final class SystemMessageConstant {

    /**
     * 禁止实例化常量类
     */
    private SystemMessageConstant() {}

    public static final String SERVER_ERROR = "服务器异常";
    // 缓存等待失败的原因仅记录在服务端
    public static final String CACHE_WAIT_TIMEOUT = "等待缓存重建超时";
    public static final String CACHE_WAIT_INTERRUPTED = "等待缓存重建被中断";
}
