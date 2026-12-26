package com.ease2k.life.review.controller;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.marketing.exception.VoucherException;
import com.ease2k.life.review.service.VoucherOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 优惠券订单管理
 */
@RestController
@RequestMapping("/voucher-order")
@Tag(name = "优惠券订单相关接口")
@RequiredArgsConstructor
public class VoucherOrderController {
    // 秒杀受理与个人订单查询服务。
    private final VoucherOrderService orders;

    /**
     * 抢购秒杀优惠券
     * @param id 优惠券 ID
     * @return 已受理的订单号，最终下单结果需另行查询
     * @throws VoucherException 活动不可用、库存不足、重复抢购或无法受理请求
     */
    @PostMapping("/seckill/{id}")
    @Operation(summary = "抢购秒杀优惠券")
    public Result seckillVoucher(@PathVariable Long id) {
        return orders.seckill(id);
    }

    /**
     * 查询当前用户的秒杀结果
     * @param id 订单 ID
     * @return 处理中、下单成功或下单失败的状态，失败时包含原因
     * @throws VoucherException 找不到本人的受理结果和订单记录
     */
    @GetMapping("/{id}")
    public Result result(@PathVariable Long id) {
        return orders.result(id);
    }

    /**
     * 按订单号倒序查询当前用户的优惠券订单
     * @param state 状态筛选
     * @param current 页码，小于 1 时按第 1 页查询
     * @return 已入库的订单列表，每页最多 10 条
     */
    @GetMapping("/mine")
    public Result mine(@RequestParam(defaultValue = "1") int current,
                       @RequestParam(defaultValue = "0") int state) {
        return orders.mine(current, state);
    }
}
