package com.ease2k.life.merchant.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.common.page.PageRequest;
import java.util.List;

/**
 * 商铺服务接口
 */
public interface ShopService extends IService<Shop> {

    /**
     * 根据 ID 查询商铺详情，商铺不存在时抛出业务异常
     * @param id 商铺 ID
     * @return 商铺详情
     */
    Shop queryShopById(Long id);

    /**
     * 在同一快照内核验置顶商铺并分页，城市不匹配时不占位置。
     * @param featured 推荐编号
     * @param city 规范化城市，空表示全部
     * @param page 页码与页长
     * @return 按推荐优先、编号升序排列的商铺
     */
    List<Shop> recommended(long featured, String city, PageRequest page);
}
