package com.ease2k.review.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.ease2k.review.entity.Shop;

/**
 * 商铺服务接口
 */
public interface IShopService extends IService<Shop> {

    /**
     * 根据 ID 查询商铺详情，商铺不存在时抛出业务异常
     * @param id 商铺 ID
     * @return 商铺详情
     */
    Shop queryShopById(Long id);
}
