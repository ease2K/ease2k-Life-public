package com.ease2k.life.review.utils;

import com.ease2k.life.user.utils.LoginKeys;

import com.ease2k.life.common.page.PageRequest;

/**
 * 用户昵称和分页常量
 */
public class SystemConstants {
    // 默认昵称前缀
    public static final String USER_NICK_NAME_PREFIX = LoginKeys.USER_NICK_NAME_PREFIX;
    // 默认每页记录数
    public static final int DEFAULT_PAGE_SIZE = com.ease2k.life.merchant.service.ShopGeoService.DEFAULT_PAGE_SIZE;
    // 每页最大记录数
    public static final int MAX_PAGE_SIZE = 10;

    /**
     * 点评列表只需当前页，限定为整型页码和服务端固定页长，避免拼接外部 SQL。
     * @param current 页码，小于一时查询首页
     * @param size 服务端指定的页长
     * @return MySQL 分页子句
     */
    public static String pageLimit(int current, int size) {
        long offset = new PageRequest(current, size).offset();
        return "LIMIT " + offset + ", " + size;
    }
}
