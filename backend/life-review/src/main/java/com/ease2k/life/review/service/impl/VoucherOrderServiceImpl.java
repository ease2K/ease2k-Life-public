package com.ease2k.life.review.service.impl;

import com.ease2k.life.marketing.service.impl.SeckillQueue;
import com.ease2k.life.marketing.service.impl.VoucherOrderRecords;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.service.VoucherOrderService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * 将营销中心的业务结果适配为原有点评接口响应。
 */
@Service
@Qualifier("reviewTransactionManager")
public class VoucherOrderServiceImpl extends VoucherOrderRecords implements VoucherOrderService {
    private final com.ease2k.life.marketing.service.VoucherTradeService trade;

    /**
     * 复用营销中心的预扣队列。
     * @param trade 门店交易资格
     * @param queue 秒杀队列
     */
    public VoucherOrderServiceImpl(com.ease2k.life.marketing.service.VoucherTradeService trade, SeckillQueue queue) {
        super(queue);
        this.trade = trade;
    }

    /**
     * 返回受理编号，最终结果由异步消费者写入。
     * @param voucherId 优惠券编号
     * @return 字符串订单号
     */
    @Override
    public Result seckill(Long voucherId) {
        trade.check(voucherId, 1);
        return Result.ok(reserveOrder(voucherId));
    }

    /**
     * 保留查询成功但下单失败时的业务状态。
     * @param id 订单编号
     * @return 当前用户的秒杀结果
     */
    @Override
    public Result result(Long id) {
        return Result.ok(orderState(id));
    }

    /**
     * 按原有分页规则返回本人订单。
     * @param state 状态筛选
     * @param current 页码
     * @return 订单摘要列表
     */
    @Override
    public Result mine(int current, int state) {
        return Result.ok(myOrders(current, state));
    }
}
