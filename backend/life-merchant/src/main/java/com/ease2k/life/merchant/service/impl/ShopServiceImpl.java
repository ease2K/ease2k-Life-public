package com.ease2k.life.merchant.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.life.merchant.service.ShopCache;
import com.ease2k.life.merchant.constant.ShopMessageConstant;
import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.common.page.PageRequest;
import java.util.List;
import com.ease2k.life.merchant.exception.ShopException;
import com.ease2k.life.merchant.mapper.ShopMapper;
import com.ease2k.life.merchant.service.ShopService;
import com.ease2k.life.merchant.service.ShopGeoService;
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
public class ShopServiceImpl extends ServiceImpl<ShopMapper, Shop> implements ShopService {

    // 商铺详情查询与缓存失效共用的客户端。
    @Resource
    private ShopCache cacheClient;
    @Resource
    private ShopGeoService geo;

    /**
     * 缓存空值和数据库查无记录时均返回相同的商铺业务提示
     * @param id 商铺 ID
     * @return 商铺详情
     */
    @Override
    public Shop queryShopById(Long id) {
        Shop shop = cacheClient.loadShop(id, this::getById);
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
            cacheClient.evictShop(shop.getId());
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
            cacheClient.evictShop(shop.getId());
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
        cacheClient.evictShop(shopId);
        return true;
    }

    /**
     * 在同一快照内核验置顶商铺并分页，城市不匹配时不占位置。
     * @param featured 推荐编号
     * @param city 规范化城市，空表示全部
     * @param page 页码与页长
     * @return 按推荐优先、编号升序排列的商铺
     */
    @Override
    @Transactional(transactionManager = "reviewTransactionManager", readOnly = true,
            isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public List<Shop> recommended(long featured, String city, PageRequest page) {
        Shop pin = baseMapper.featured(featured, city);
        boolean first = pin != null && page.offset() == 0;
        // 后续页跳过前页已展示的普通商铺，置顶店在所有普通页中排除。
        long offset = pin == null ? page.offset() : Math.max(0, page.offset() - 1);
        List<Shop> result = new java.util.ArrayList<>();
        if (first) result.add(pin);
        result.addAll(baseMapper.ordinary(featured, city, offset, page.size() - result.size()));
        return result;
    }
}
