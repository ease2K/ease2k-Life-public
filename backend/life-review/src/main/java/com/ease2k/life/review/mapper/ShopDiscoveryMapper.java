package com.ease2k.life.review.mapper;

import com.ease2k.life.merchant.entity.Shop;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * 先筛选并排序，再限制结果数。排序字段由固定分支决定，关键词只作字面量匹配。
 */
public interface ShopDiscoveryMapper {
    /**
     * 补充静态定位中心表未覆盖的城市，不公开商铺统计。
     * @return 已有商铺的城市名称
     */
    @org.apache.ibatis.annotations.Select("SELECT DISTINCT city FROM tb_shop WHERE city IS NOT NULL AND city <> '' ORDER BY city")
    List<String> cities();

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
    List<Pick> recommendations(Long user, String city);
}
