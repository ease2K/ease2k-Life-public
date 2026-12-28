package com.ease2k.life.review.dto;

import com.ease2k.life.merchant.entity.Shop;
import lombok.Getter;
import lombok.Setter;

import java.io.Serial;

/**
 * 仅个人收藏列表附带分类编号，避免账号信息进入公共商铺缓存。
 */
@Getter
@Setter
public class FavoriteShop extends Shop {
    @Serial
    private static final long serialVersionUID = 1L;

    // 未分类时为空。
    private Long groupId;
}
