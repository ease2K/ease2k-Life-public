package com.ease2k.life.server.review.controller;

import com.ease2k.life.merchant.MerchantCatalogService;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.service.TakeoutAccess;
import com.ease2k.life.review.service.TakeoutService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 由点评登录拦截器保护的个人中心入口，仅在单体注册。
 */
@RestController
@RequiredArgsConstructor
public class LifeOrdersController {
    private final MerchantCatalogService catalog;

    /**
     * 个人中心按店查看订单，打烊的店也可以查询。
     * @return 可选择的门店
     */
    @GetMapping("/user/takeout/shops")
    public Result shops() {
        return Result.ok(catalog.orderShops());
    }

    private final TakeoutAccess access;
    private final TakeoutService takeout;

    /**
     * 查看当前顾客的历史订单，不要求门店正在营业。
     * @param shopId 门店编号
     * @param token 已认证的点评会话
     * @param response 用于设置顾客凭据
     * @return 顾客订单页
     */
    @PostMapping("/user/takeout/orders")
    public Result orders(@RequestParam(defaultValue = "25") long shopId, @RequestHeader("authorization") String token, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return Result.ok(access.enter(shopId, takeout.accountHome(shopId), true, token, response));
    }
}
