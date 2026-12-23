package com.ease2k.review.mapper;

import com.ease2k.review.entity.Shop;
import org.apache.ibatis.annotations.*;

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
    @Select("SELECT EXISTS(SELECT 1 FROM tb_shop_favorite WHERE user_id=#{user} AND shop_id=#{shop})")
    boolean favorite(long user, long shop);

    /**
     * 重复收藏保留最初时间，重试不会改变排序。
     * @param user 登录账号
     * @param shop 商铺 ID
     */
    @Insert("INSERT INTO tb_shop_favorite(user_id,shop_id,recorded_at) VALUES(#{user},#{shop},UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE shop_id=#{shop}")
    void save(long user, long shop);

    /**
     * 再次浏览只刷新时间。
     * @param user 登录账号
     * @param shop 商铺 ID
     */
    @Insert("INSERT INTO tb_shop_history(user_id,shop_id,recorded_at) VALUES(#{user},#{shop},UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE recorded_at=UTC_TIMESTAMP(6)")
    void visit(long user, long shop);

    /**
     * 持有账号锁时一次最多新增一家，按列表排序只需淘汰第 101 家。
     * @param user 登录账号
     */
    @Delete("""
            DELETE FROM tb_shop_history WHERE user_id=#{user} AND shop_id IN
              (SELECT shop_id FROM (SELECT shop_id FROM tb_shop_history WHERE user_id=#{user}
                ORDER BY recorded_at DESC,shop_id DESC LIMIT 100,1) expired)
            """)
    void trim(long user);

    /**
     * 分页读取收藏或历史，表名由固定分支选择。
     * @param user 登录账号
     * @param history 是否查历史
     * @param offset 已跳过的条数
     * @return 最近的商铺
     */
    @Select("""
            <script>
            SELECT s.* FROM
            <choose><when test="history">tb_shop_history</when><otherwise>tb_shop_favorite</otherwise></choose>
            r JOIN tb_shop s ON s.id=r.shop_id WHERE r.user_id=#{user}
            ORDER BY r.recorded_at DESC,r.shop_id DESC LIMIT #{offset},10
            </script>
            """)
    List<Shop> list(long user, boolean history, long offset);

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
    @Delete("<script>DELETE FROM tb_shop_history WHERE user_id=#{user} <if test='shop != null'>AND shop_id=#{shop}</if></script>")
    void forget(long user, Long shop);
}
