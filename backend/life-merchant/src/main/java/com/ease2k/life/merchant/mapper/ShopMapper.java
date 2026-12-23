package com.ease2k.life.merchant.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.life.merchant.entity.Shop;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 商铺数据访问接口
 */
public interface ShopMapper extends BaseMapper<Shop> {

    /**
     * 串行读取变更前的索引归属，避免并发迁移遗留旧成员
     * @param id 商铺 ID
     * @return 原商铺位置与分类
     */
    @Select("SELECT id, city, type_id, x, y FROM tb_shop WHERE id = #{id} FOR UPDATE")
    Shop lockLocation(long id);

    /**
     * Redis 不可用时按球面距离分页，距离单位为米
     * @param typeId 分类，零表示全部
     * @param city 城市，空表示不限
     * @param x 经度
     * @param y 纬度
     * @param radius 搜索半径
     * @param offset 跳过条数
     * @param size 页大小
     * @return 当前页商铺
     */
    List<Shop> nearby(int typeId, String city, double x, double y, int radius, int offset, int size);
}
