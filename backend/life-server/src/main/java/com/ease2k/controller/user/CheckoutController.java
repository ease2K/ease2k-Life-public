package com.ease2k.controller.user;

import com.ease2k.constant.ShopStatusMessageConstant;
import com.ease2k.dto.OrdersSubmitDTO;
import com.ease2k.exception.ShopStatusException;
import com.ease2k.life.CheckoutService;
import com.ease2k.result.Result;
import com.ease2k.service.ShopStatusService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 只允许当前顾客试算当前店铺的购物袋。
 */
@RestController
@RequiredArgsConstructor
public class CheckoutController {
    private final CheckoutService checkout;
    private final ShopStatusService status;

    /**
     * 与下单共用手动营业开关及门店时段。
     * @param request 结算选项
     * @return 服务端费用明细与确认标识
     * @throws ShopStatusException 当前未营业
     */
    @PostMapping("/user/order/quote")
    public Result<CheckoutService.Quote> quote(@RequestBody OrdersSubmitDTO request) {
        if (status.getStatus() != 1) throw new ShopStatusException(ShopStatusMessageConstant.CLOSED);
        return Result.success(checkout.preview(request));
    }
}
