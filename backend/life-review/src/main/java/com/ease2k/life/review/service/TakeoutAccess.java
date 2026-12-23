package com.ease2k.life.review.service;

import jakarta.servlet.http.HttpServletResponse;

/**
 * 联合运行时由 Life 提供顾客登录，独立点评不依赖外卖实现。
 */
public interface TakeoutAccess {
    /**
     * 用户中心是否可进入外卖订单。
     * @return 当前部署已配置顾客端时为真
     */
    boolean enabled();

    /**
     * 为当前登录用户创建受限的顾客会话。
     * @param shopId 点餐商铺编号
     * @param home 已校验的顾客端首页
     * @param orders 是否直接查看历史订单
     * @param token 当前点评会话
     * @param response 用于写入仅服务端可读的 Cookie
     * @return 顾客端页面地址
     */
    String enter(long shopId, String home, boolean orders, String token, HttpServletResponse response);
}
