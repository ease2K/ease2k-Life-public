package com.ease2k.life.merchant.service;

import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.exception.ShopException;

import java.util.List;

/**
 * 商铺地理位置索引与距离查询
 */
public interface ShopGeoService {
    // 保持历史地理索引和按分类分页的读取口径。
    String SHOP_GEO_KEY = "shop:geo:";
    int DEFAULT_PAGE_SIZE = 5;

    /**
     * 按直线距离升序查询
     * @param typeId 分类，零表示全部
     * @param city 城市，空表示不限
     * @param current 页码
     * @param x 用户经度
     * @param y 用户纬度
     * @param radius 半径，单位米
     * @return 带距离的商铺
     * @throws ShopException 坐标或范围无效
     */
    List<Shop> nearby(int typeId, String city, int current, Double x, Double y, int radius);

    /**
     * 分批重建全部城市和分类的索引
     */
    void rebuild();

    /**
     * 商铺事务提交后同步索引
     * @param before 原商铺，新增时为空
     * @param id 商铺 ID
     */
    void changed(Shop before, long id);
}
