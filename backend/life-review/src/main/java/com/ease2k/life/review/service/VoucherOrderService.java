package com.ease2k.life.review.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.ease2k.life.marketing.entity.VoucherOrder;
import com.ease2k.life.review.dto.Result;

/**
 * 优惠券订单服务接口
 */
public interface VoucherOrderService extends IService<VoucherOrder> {
    /**
     * 抢购秒杀优惠券
     * @param voucherId 优惠券 ID
     * @return 已受理的订单号，最终下单结果需另行查询
     * @throws VoucherException 活动不可用、库存不足、重复抢购或无法受理请求
     */
    Result seckill(Long voucherId);

    /**
     * 查询当前用户的秒杀结果
     * @param id 订单 ID
     * @return 处理中、下单成功或下单失败的状态，失败时包含原因
     * @throws VoucherException 找不到本人的受理结果和订单记录
     */
    Result result(Long id);

    /**
     * 按订单号倒序查询当前用户的优惠券订单
     * @param current 页码，小于 1 时按第 1 页查询
     * @return 已入库的订单列表，每页最多 10 条
     */
    default Result mine(int current) {
        return mine(current, 0);
    }

    /**
     * 筛选本人订单后再分页。
     * @param current 页号
     * @param state 状态筛选
     * @return 本人订单
     */
    Result mine(int current, int state);
}
