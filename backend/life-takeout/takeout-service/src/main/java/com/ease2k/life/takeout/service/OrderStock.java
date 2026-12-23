package com.ease2k.life.takeout.service;

import com.ease2k.life.takeout.entity.OrderDetail;
import java.util.List;

/**
 * 联合部署提供门店库存校验，独立外卖不依赖平台库存表。
 */
public interface OrderStock {
    /**
     * 在订单事务内锁定并检查本单商品，实际扣减仍由明细触发器完成。
     * @param shop 当前门店
     * @param details 已计价的订单明细
     */
    void check(long shop, List<OrderDetail> details);
}
