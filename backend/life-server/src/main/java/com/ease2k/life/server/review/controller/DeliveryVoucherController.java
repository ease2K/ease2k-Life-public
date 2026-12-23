package com.ease2k.life.server.review.controller;

import com.ease2k.life.server.DeliveryCoupons;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 仅联合部署开放，使用点评登录拦截器和响应格式。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/voucher/delivery")
public class DeliveryVoucherController {
    private final DeliveryCoupons coupons;

    /**
     * 游客可查看活动，登录后额外返回个人状态。
     * @param id 门店编号
     * @return 外卖满减活动
     */
    @GetMapping("/shop/{id}")
    public Result shop(@PathVariable long id) {
        var user = UserHolder.getUser();
        return Result.ok(coupons.offers(id, user == null ? null : user.getId()));
    }

    /**
     * 领取本人的免费外卖券。
     * @param id 活动编号
     * @return 领取结果
     */
    @PostMapping("/claim/{id}")
    public Result claim(@PathVariable long id) {
        coupons.claim(id, UserHolder.getUser().getId());
        return Result.ok();
    }

    /**
     * 查询本人已领取的外卖券。
     * @return 含核销及过期状态的券列表
     */
    @GetMapping("/mine")
    public Result mine() {
        return Result.ok(coupons.offers(null, UserHolder.getUser().getId()));
    }
}
