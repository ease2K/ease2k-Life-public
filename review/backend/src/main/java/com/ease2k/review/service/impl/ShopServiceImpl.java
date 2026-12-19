package com.ease2k.review.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.review.cache.CacheClient;
import com.ease2k.review.cache.CachePolicy;
import com.ease2k.review.constant.ShopMessageConstant;
import com.ease2k.review.entity.Shop;
import com.ease2k.review.exception.ShopException;
import com.ease2k.review.mapper.ShopMapper;
import com.ease2k.review.service.IShopService;
import com.ease2k.review.service.IShopGeoService;
import jakarta.annotation.Resource;
import org.springframework.transaction.annotation.Transactional;

import java.io.Serializable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * 商铺服务实现
 */
@Service
@Qualifier("reviewTransactionManager")
public class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements IShopService {

    // 商铺详情查询与缓存失效共用的客户端。
    @Resource
    private CacheClient cacheClient;
    @Resource
    private IShopGeoService geo;

    /**
     * 缓存空值和数据库查无记录时均返回相同的商铺业务提示
     * @param id 商铺 ID
     * @return 商铺详情
     */
    @Override
    public Shop queryShopById(Long id) {
        Shop shop = cacheClient.query(CachePolicy.SHOP, id, Shop.class, this::getById);
        if (shop == null) {
            throw new ShopException(ShopMessageConstant.SHOP_NOT_FOUND);
        }
        return shop;
    }

    /**
     * 新增成功后清除该 ID 可能已有的空值缓存
     * @param shop 待新增的商铺
     * @return 是否新增成功
     */
    @Override
    @Transactional("reviewTransactionManager")
    public boolean save(Shop shop) {
        boolean saved = super.save(shop);
        if (saved) {
            geo.changed(null, shop.getId());
            cacheClient.delete(CachePolicy.SHOP, shop.getId());
        }
        return saved;
    }

    /**
     * 数据库更新成功后删除旧详情，下次查询重新加载
     * @param shop 包含商铺 ID 的更新内容
     * @return 是否更新成功
     */
    @Override
    @Transactional("reviewTransactionManager")
    public boolean updateById(Shop shop) {
        Shop before = shop.getId() == null ? null : baseMapper.lockLocation(shop.getId());
        boolean updated = super.updateById(shop);
        if (updated) {
            geo.changed(before, shop.getId());
            cacheClient.delete(CachePolicy.SHOP, shop.getId());
        }
        return updated;
    }
    /**
     * 按主键删除后移除旧坐标和详情
     * @param id 商铺 ID
     * @return 是否删除成功
     */
    @Override
    @Transactional("reviewTransactionManager")
    public boolean removeById(Serializable id) {
        long shopId = Long.parseLong(id.toString());
        Shop before = baseMapper.lockLocation(shopId);
        if (before == null || !super.removeById(id)) return false;
        geo.changed(before, shopId);
        cacheClient.delete(CachePolicy.SHOP, shopId);
        return true;
    }
}
