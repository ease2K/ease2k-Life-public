package com.ease2k.review.mapper;

import com.ease2k.review.entity.Shop;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 先筛选并排序，再限制结果数。排序字段由固定分支决定，关键词只作字面量匹配。
 */
public interface ShopDiscoveryMapper {
    /**
     * 每个词都须命中至少一个字段，综合排序优先完整店名、店名前缀和店名包含。
     * @param terms 以空白拆分的关键词
     * @param phrase 去除首尾空白的原短语
     * @param city 城市，空值表示全站
     * @param typeId 分类，零表示不限
     * @param budget 人均上限，单位元，零表示不限
     * @param sort 固定排序代码
     * @param offset 跳过的记录数
     * @return 当前页商铺
     */
    @Select("""
            <script>
            SELECT s.* FROM tb_shop s LEFT JOIN tb_shop_type t ON t.id=s.type_id
            WHERE 1=1
            <if test="city != null">AND s.city=#{city}</if>
            <if test="typeId != 0">AND s.type_id=#{typeId}</if>
            <if test="budget != 0">AND s.avg_price BETWEEN 1 AND #{budget}</if>
            <foreach collection="terms" item="term">
              AND (LOCATE(#{term},s.name)>0 OR LOCATE(#{term},s.area)>0 OR LOCATE(#{term},s.address)>0
                   OR LOCATE(#{term},s.city)>0 OR LOCATE(#{term},t.name)>0)
            </foreach>
            ORDER BY
            <choose>
              <when test="sort == 'PRICE'">IF(s.avg_price>0,0,1),s.avg_price,</when>
              <when test="sort == 'SALES'">s.sold DESC,</when>
              <when test="sort == 'RELEVANCE' and !terms.isEmpty()">
                (s.name=#{phrase}) DESC,(LOCATE(#{phrase},s.name)=1) DESC,
                (<foreach collection="terms" item="term" separator="+">(LOCATE(#{term},s.name)>0)</foreach>) DESC,
              </when>
            </choose>
            s.score DESC,s.comments DESC,s.id LIMIT #{offset},10
            </script>
            """)
    List<Shop> search(List<String> terms, String phrase, String city, long typeId, int budget, String sort, long offset);

    /**
     * 推荐原因仅用于本次展示，不写入商铺实体缓存。
     */
    @Getter
    @Setter
    class Pick extends Shop {
        private String reason;
    }

    /**
     * 近期收藏权重为 3，浏览为 1。同一商铺取较强信号，商圈匹配须同城。
     * 先推荐未收藏且近期未看过的商铺，候选不足时用已看过的店补齐。
     * @param user 已认证的账号，访客和关闭个性化时为空
     * @param city 当前城市，空值表示全站
     * @return 最多五家商铺和推荐理由
     */
    @Select("""
            <script>
            <if test="user != null">
            WITH signals AS (
                (SELECT shop_id,3 AS weight FROM tb_shop_favorite WHERE user_id=#{user}
                 ORDER BY recorded_at DESC,shop_id DESC LIMIT 50)
                UNION ALL
                (SELECT shop_id,1 AS weight FROM tb_shop_history WHERE user_id=#{user}
                 ORDER BY recorded_at DESC,shop_id DESC LIMIT 20)
            ), recent AS (
                SELECT shop_id,MAX(weight) AS weight FROM signals GROUP BY shop_id
            ), interests AS (
                SELECT s.type_id,s.city,s.area,r.weight FROM recent r JOIN tb_shop s ON s.id=r.shop_id
            ), categories AS (
                SELECT type_id,SUM(weight) AS points,MAX(weight) AS strongest FROM interests GROUP BY type_id
            ), areas AS (
                SELECT city,area,SUM(weight) AS points FROM interests WHERE area!='' AND city!='' GROUP BY city,area
            )
            </if>
            SELECT s.*,
            <choose>
              <when test="user != null">
                CASE WHEN r.shop_id IS NOT NULL THEN IF(r.weight=3,'已收藏','最近浏览')
                     WHEN c.strongest=3 THEN '与你收藏的店同类'
                     WHEN c.strongest=1 THEN '与你浏览的店同类'
                     WHEN a.points IS NOT NULL THEN '你关注过的商圈'
                     ELSE '综合口碑' END
              </when>
              <otherwise>'综合口碑'</otherwise>
            </choose>
            AS reason FROM tb_shop s
            <if test="user != null">
              LEFT JOIN recent r ON r.shop_id=s.id
              LEFT JOIN categories c ON c.type_id=s.type_id
              LEFT JOIN areas a ON a.city=s.city AND a.area=s.area
            </if>
            <if test="city != null">WHERE s.city=#{city}</if>
            ORDER BY
            <if test="user != null">
              (r.shop_id IS NOT NULL), (COALESCE(c.points,0)*2+COALESCE(a.points,0)) DESC,
            </if>
            s.score DESC,s.comments DESC,s.sold DESC,s.id LIMIT 5
            </script>
            """)
    List<Pick> recommendations(Long user, String city);
}
