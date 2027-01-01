package com.ease2k.life.takeout.service;

import com.ease2k.life.takeout.entity.OrderDetail;
import java.util.List;
import java.util.Map;

/**
 * 联合部署提供门店库存校验，独立外卖不依赖平台库存表。
 */
public interface OrderStock {
    /**
     * 在取消状态写入前锁定预扣商品，独立版无需回补。
     * @param orderId 已锁定的订单
     */
    default void lockForReturn(long orderId) {}

    /**
     * 批量取消时允许实现按全批商品统一排序。
     * @param orderIds 已锁定的订单
     */
    default void lockForReturn(List<Long> orderIds) {
        orderIds.forEach(this::lockForReturn);
    }

    /**
     * 复购时只读门店库存，不预占商品。
     * @param shop 当前门店
     * @return 类型与编号拼接为键的剩余份数，-1 表示不限量
     */
    Map<String, Long> available(long shop);

    /**
     * 在订单事务内锁定并检查本单商品，实际扣减仍由明细触发器完成。
     * @param shop 当前门店
     * @param details 已计价的订单明细
     */
    void check(long shop, List<OrderDetail> details);
}
