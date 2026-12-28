package com.ease2k.life.merchant.service;

import com.ease2k.life.merchant.entity.Shop;

import java.util.function.Function;

/**
 * 商铺中心只声明详情缓存所需操作，锁与缓存策略由点评适配。
 */
public interface ShopCache {
    /**
     * 分类增删改后清理所有节点共享的有序列表。
     */
    void evictTypes();

    /**
     * 回源过程由商铺服务提供，保留原有空值缓存。
     * @param id 商铺编号
     * @param loader 数据库查询
     * @return 商铺详情，查无记录时为空
     */
    Shop loadShop(Long id, Function<Long, Shop> loader);

    /**
     * 按原有事务完成规则清理详情。
     * @param id 商铺编号
     */
    void evictShop(Long id);
}
