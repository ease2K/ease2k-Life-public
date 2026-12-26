package com.ease2k.life.review.controller;

import com.ease2k.life.marketing.service.VoucherTradeService;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 顾客交易操作只接受登录会话中的顾客身份。
 */
@RestController
@RequestMapping("/voucher-order")
@RequiredArgsConstructor
public class VoucherTradeController {
    private final VoucherTradeService trade;
    private final com.ease2k.life.marketing.service.VoucherVerificationService verification;
    private final com.ease2k.life.marketing.service.VoucherRefundService refunds;
    private final com.ease2k.life.marketing.service.VoucherPaymentService payments;

    /**
     * 购买已上架的普通券。
     * @param id 券号
     * @return 新订单编号
     */
    @PostMapping("/buy/{id}")
    public Result buy(@PathVariable long id) {
        return Result.ok(trade.buy(UserHolder.getUser().getId(), id));
    }

    /**
     * 模拟支付。
     * @param id 订单号
     * @return 操作结果
     */
    @PostMapping("/{id}/pay")
    public Result pay(@PathVariable long id) {
        payments.pay(id, UserHolder.getUser().getId());
        return Result.ok();
    }

    /**
     * 主动取消。
     * @param id 订单号
     * @return 操作结果
     */
    @PostMapping("/{id}/cancel")
    public Result cancel(@PathVariable long id) {
        payments.cancel(id, UserHolder.getUser().getId());
        return Result.ok();
    }

    /**
     * 查询本人订单快照与时间线。
     * @param id 订单编号
     * @return 订单详情
     */
    @GetMapping("/{id}/detail")
    public Result detail(@PathVariable long id) {
        return Result.ok(payments.detail(id, UserHolder.getUser().getId()));
    }

    /**
     * 申请全额模拟退款。
     * @param id 订单号
     * @return 操作结果
     */
    @PostMapping("/{id}/refund")
    public Result refund(@PathVariable long id) {
        refunds.request(id, UserHolder.getUser().getId());
        return Result.ok();
    }

    /**
     * 短期凭证禁止浏览器或代理缓存。
     * @param id 订单号
     * @return 动态核销码
     */
    @PostMapping("/{id}/code")
    public org.springframework.http.ResponseEntity<Result> code(@PathVariable long id) {
        return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(Result.ok(verification.issue(id, UserHolder.getUser().getId())));
    }
}
