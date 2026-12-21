package com.ease2k.life.common.context;

import java.util.function.Supplier;

/**
 * 只管理当前线程的绑定和恢复，身份与门店各自持有独立的存储。
 */
public final class ThreadContext {
    /**
     * 工具类不允许实例化。
     */
    private ThreadContext() {}

    /**
     * 空值表示解除绑定，避免线程复用时保留请求数据。
     * @param slot 当前业务的线程变量
     * @param value 新值或空
     * @param <T> 上下文类型
     */
    public static <T> void bind(ThreadLocal<T> slot, T value) {
        if (value == null) {
            slot.remove();
        } else {
            slot.set(value);
        }
    }

    /**
     * 临时覆盖上下文，嵌套调用或业务抛错都恢复进入前的值。
     * @param slot 当前业务的线程变量
     * @param value 临时值
     * @param operation 同步业务操作
     * @param <T> 上下文类型
     * @param <R> 操作结果类型
     * @return 操作结果
     */
    public static <T, R> R within(ThreadLocal<T> slot, T value, Supplier<R> operation) {
        T previous = slot.get();
        try {
            bind(slot, value);
            return operation.get();
        } finally {
            bind(slot, previous);
        }
    }
}
