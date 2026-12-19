package com.ease2k.authorization;

import java.util.function.Supplier;

/**
 * 在同一请求、事务和缓存调用中传递已核验的门店。独立单店运行时不设置。
 */
public final class MerchantScope {
    private static final ThreadLocal<Long> SHOP = new ThreadLocal<>();

    /**
     * 工具类不允许实例化。
     */
    private MerchantScope() {}

    /**
     * 读取已核验门店，未绑定时沿用独立运行逻辑。
     * @return 当前商铺编号或空
     */
    public static Long current() {
        return SHOP.get();
    }

    /**
     * 在请求结束或任务退出时移除线程状态。
     * @param id 门店编号，空表示清理
     */
    public static void bind(Long id) {
        if (id == null) SHOP.remove();
        else SHOP.set(id);
    }

    /**
     * 临时读取某家门店，结束后恢复调用者上下文。
     * @param id 门店编号
     * @param operation 门店操作
     * @param <T> 返回类型
     * @return 操作结果
     */
    public static <T> T within(long id, Supplier<T> operation) {
        Long previous = current();
        try {
            bind(id);
            return operation.get();
        } finally {
            bind(previous);
        }
    }

    /**
     * 缓存和失效补偿共用完整键，异步重试无需再次推导门店。
     * @param key 原业务键
     * @return 当前门店的业务键
     */
    public static String key(Object key) {
        return current() == null ? key.toString() : current() + ":" + key;
    }
}
