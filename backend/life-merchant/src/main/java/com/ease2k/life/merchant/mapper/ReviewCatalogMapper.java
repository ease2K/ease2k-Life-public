package com.ease2k.life.merchant.mapper;

import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.entity.ShopType;
import com.ease2k.life.merchant.ReviewCatalogService.Category;
import com.ease2k.life.merchant.ReviewCatalogService.Region;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 平台目录只读写点评库，统计不依赖外卖是否已开通。
 */
public interface ReviewCatalogMapper {
    /**
     * 使用正式店铺共用的主键串行判重，随申请事务回滚。
     * @param name 规范化的待审店名
     */
    @Insert("INSERT INTO tb_shop_name(name) VALUES(REGEXP_REPLACE(#{name},'^[[:space:]]+|[[:space:]]+$',''))")
    void reserveName(String name);

    /**
     * 每笔申请只释放一份占用，不影响同名旧店。
     * @param name 待审申请原店名
     * @return 命中的名称数
     */
    @Update("UPDATE tb_shop_name SET claims=claims-1 WHERE name=REGEXP_REPLACE(#{name},'^[[:space:]]+|[[:space:]]+$','') AND claims>0")
    int releaseName(String name);

    /**
     * 当前事务仍持有行锁，只清除最后一份已释放的占用。
     * @param name 待审申请原店名
     */
    @Delete("DELETE FROM tb_shop_name WHERE name=REGEXP_REPLACE(#{name},'^[[:space:]]+|[[:space:]]+$','') AND claims=0")
    void clearName(String name);

    /**
     * 保留未关联任何商铺的分类。
     * @return 按展示顺序排列的分类
     */
    List<Category> categories();

    /**
     * 汇总商铺实际覆盖范围。
     * @return 城市和商圈分组
     */
    List<Region> regions();

    /**
     * 分类表没有名称唯一键，分类写入按主键顺序锁定后再判重。
     * @return 最新分类列表
     */
    @Select("SELECT id,name,sort FROM tb_shop_type ORDER BY id FOR UPDATE")
    List<ShopType> lockTypes();

    /**
     * 资料编辑持有目标分类的共享锁，避免与删除并发。
     * @param id 分类编号
     * @return 存在的分类编号
     */
    @Select("SELECT id FROM tb_shop_type WHERE id=#{id} FOR SHARE")
    Long holdType(long id);

    /**
     * 删除前检查当前引用。
     * @param id 分类编号
     * @return 首家关联商铺，未使用时为空
     */
    @Select("SELECT id FROM tb_shop WHERE type_id=#{id} LIMIT 1 FOR UPDATE")
    Long usage(long id);

    /**
     * 仅更新允许平台编辑的资料，空均价写回 NULL。
     * @param shop 校验后的商铺
     */
    @Update("""
            UPDATE tb_shop SET name=#{name},type_id=#{typeId},images=#{images},city=#{city},area=#{area},
            address=#{address},x=#{x},y=#{y},avg_price=#{avgPrice},open_hours=#{openHours} WHERE id=#{id}
            """)
    void updateProfile(Shop shop);

    /**
     * 在同一事务内确认迁移范围并保留原地理索引信息。
     * @param city 原城市
     * @param area 原商圈
     * @param wholeCity 是否包含全部商圈
     * @return 已锁定的商铺
     */
    List<Shop> lockRegion(String city, String area, boolean wholeCity);

    /**
     * 批量调整已锁定的商铺，避免影响锁定后新增的记录。
     * @param rows 已锁定的商铺
     * @param wholeCity 是否保留原商圈
     * @param targetCity 目标城市
     * @param targetArea 目标商圈
     */
    void moveRegion(List<Shop> rows, boolean wholeCity, String targetCity, String targetArea);
}
