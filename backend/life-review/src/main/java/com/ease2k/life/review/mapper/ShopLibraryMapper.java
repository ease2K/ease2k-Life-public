package com.ease2k.life.review.mapper;

import com.ease2k.life.merchant.entity.Shop;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Update;
import com.ease2k.life.review.dto.FavoriteShop;

import java.util.List;

/**
 * 收藏和浏览历史仅按登录账号读写，商铺信息始终读取当前值。
 */
public interface ShopLibraryMapper {
    /**
     * 用稳定的账号行串行化同一用户的写操作，包括首次浏览和清空。
     * @param user 登录账号
     * @return 存在的账号 ID
     */
    @Select("SELECT id FROM tb_user WHERE id=#{user} FOR UPDATE")
    Long lockUser(long user);

    /**
     * 锁定目标直到关系写入，避免商铺被并发删除。
     * @param shop 商铺 ID
     * @return 存在的商铺 ID
     */
    @Select("SELECT id FROM tb_shop WHERE id=#{shop} FOR SHARE")
    Long lockShop(long shop);

    /**
     * 查询当前用户的收藏状态。
     * @param user 登录账号
     * @param shop 商铺 ID
     * @return 是否收藏
     */
    boolean favorite(long user, long shop);

    /**
     * 重复收藏保留最初时间，重试不会改变排序。
     * @param user 登录账号
     * @param shop 商铺 ID
     */
    void save(long user, long shop);

    /**
     * 再次浏览只刷新时间。
     * @param user 登录账号
     * @param shop 商铺 ID
     */
    void visit(long user, long shop);

    /**
     * 持有账号锁时一次最多新增一家，按列表排序只需淘汰第 101 家。
     * @param user 登录账号
     */
    void trim(long user);

    /**
     * 分页读取历史。
     * @param user 登录账号
     * @param offset 已跳过的条数
     * @return 最近浏览的商铺
     */
    List<Shop> history(long user, long offset);

    /**
     * 先按账号和分类筛选，再按收藏时间分页。
     * @param user 登录账号
     * @param groupId 空为全部，零为未分类
     * @param offset 已跳过的条数
     * @return 附带分类编号的商铺
     */
    List<FavoriteShop> favorites(long user, Long groupId, long offset);

    /**
     * 顾客自建分类，不返回账号信息。
     * @param id 分类编号
     * @param name 分类名称
     */
    record FavoriteGroup(long id, String name) {}

    /**
     * 读取本人的分类，包括空分类。
     * @param user 登录账号
     * @return 按创建顺序排列的分类
     */
    @Select("SELECT id,name FROM tb_shop_favorite_group WHERE user_id=#{user} ORDER BY id")
    List<FavoriteGroup> groups(long user);

    /**
     * 核对分类归属。
     * @param user 登录账号
     * @param groupId 分类编号
     * @return 是否属于本人
     */
    @Select("SELECT COUNT(*) FROM tb_shop_favorite_group WHERE user_id=#{user} AND id=#{groupId}")
    boolean ownsGroup(long user, long groupId);

    /**
     * 新增分类。
     * @param user 登录账号
     * @param name 分类名称
     */
    @Insert("INSERT INTO tb_shop_favorite_group(user_id,name) VALUES(#{user},#{name})")
    void createGroup(long user, String name);

    /**
     * 重命名时保留归属关系。
     * @param user 登录账号
     * @param groupId 分类编号
     * @param name 新名称
     */
    @Update("UPDATE tb_shop_favorite_group SET name=#{name} WHERE user_id=#{user} AND id=#{groupId}")
    void renameGroup(long user, long groupId, String name);

    /**
     * 删除分类并由外键解除归属。
     * @param user 登录账号
     * @param groupId 分类编号
     * @return 删除的分类数
     */
    @Delete("DELETE FROM tb_shop_favorite_group WHERE user_id=#{user} AND id=#{groupId}")
    int deleteGroup(long user, long groupId);

    /**
     * 从分类移回未分类。
     * @param user 登录账号
     * @param shop 已收藏商铺
     */
    @Delete("DELETE FROM tb_shop_favorite_member WHERE user_id=#{user} AND shop_id=#{shop}")
    void ungroup(long user, long shop);

    /**
     * 同一收藏仅保留一个归属，重复移动不修改收藏时间。
     * @param user 登录账号
     * @param shop 已收藏商铺
     * @param groupId 目标分类
     */
    void assign(long user, long shop, long groupId);

    /**
     * 删除指定收藏。
     * @param user 登录账号
     * @param shop 商铺 ID
     */
    @Delete("DELETE FROM tb_shop_favorite WHERE user_id=#{user} AND shop_id=#{shop}")
    void unsave(long user, long shop);

    /**
     * 仅清空入口允许省略商铺。
     * @param user 登录账号
     * @param shop 商铺 ID，空表示该账号全部历史
     */
    void forget(long user, Long shop);
}
