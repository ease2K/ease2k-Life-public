package com.ease2k.life.server.controller.user;

import com.ease2k.life.server.OrderRefunds;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 顾客通过本人已完成的订单申请模拟退款。
 */
@RestController
@RequestMapping("/user/order/{id}/refund")
@RequiredArgsConstructor
public class CustomerRefundController {
    private final OrderRefunds refunds;

    /**
     * 查询本人售后进度。
     * @param id 订单主键
     * @return 实付金额与售后详情
     */
    @GetMapping
    public Result<Map<String, Object>> mine(@PathVariable long id) {
        return Result.success(refunds.mine(id));
    }

    /**
     * 申请全额或部分退款。
     * @param id 订单主键
     * @param input 申请金额和原因
     * @return 受理结果
     */
    @PostMapping
    public Result<Void> apply(@PathVariable long id, @RequestBody OrderRefunds.Application input) {
        refunds.apply(id, input);
        return Result.success();
    }

    /**
     * 申诉不允许更改原退款金额。
     * @param reason 补充说明
     */
    public record Appeal(String reason) {}

    /**
     * 商家拒绝后申请平台介入。
     * @param id 订单主键
     * @param input 申诉内容
     * @return 受理结果
     */
    @PostMapping("/appeal")
    public Result<Void> appeal(@PathVariable long id, @RequestBody Appeal input) {
        refunds.appeal(id, input.reason());
        return Result.success();
    }
}
