package com.ease2k.life.review.service;

import java.net.URI;

/**
 * 点评只依赖只读的营业状态查询，单体装配时直接调用外卖服务。
 */
@FunctionalInterface
public interface ShopStatusReader {
    /**
     * 每次读取实时状态，不缓存失败结果。
     * @param endpoint 独立运行时的外卖接口，进程内调用无需使用
     * @return 营业状态或无法确认
     */
    TakeoutStatusClient.Status read(URI endpoint);
}
