package com.ease2k.life.server.controller.user;

import com.ease2k.life.server.DeliveryCoupons;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 使用外卖顾客身份和当前门店查询结算券。
 */
@RestController
@RequiredArgsConstructor
public class OrderCouponController {
    private final DeliveryCoupons coupons;

    /**
     * 返回本人本店可选的外卖券。
     * @return 活动及门槛、抵扣金额（分）
     */
    @GetMapping("/user/order/coupons")
    public Result<List<Map<String, Object>>> available() {
        return Result.success(coupons.available());
    }
}
