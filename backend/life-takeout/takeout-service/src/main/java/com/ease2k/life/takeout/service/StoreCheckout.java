package com.ease2k.life.takeout.service;

import com.ease2k.life.takeout.dto.OrdersSubmitDTO;
import com.ease2k.life.takeout.entity.AddressBook;
import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.entity.ShoppingCart;
import com.ease2k.life.takeout.vo.OrderQuoteVO;
import com.ease2k.life.takeout.vo.OrderVO;
import java.util.List;

/**
 * Life 提供门店结算能力，独立外卖仍使用原有计价。
 */
public interface StoreCheckout {
    /**
     * 校验营业时段。
     * @param shop 当前门店
     * @return 当前是否在营业时段
     */
    boolean inHours(long shop);

    /**
     * 按当前门店经营配置和可用券生成结算试算。
     * @param request 顾客确认的地址、预约时间和券
     * @return 费用明细及复核标识
     */
    OrderQuoteVO preview(OrdersSubmitDTO request);

    /**
     * 在订单事务内复算并锁券。
     * @param request 顾客提交内容
     * @param cart 已锁定的购物袋
     * @param address 本人收货地址
     * @param order 待写入的订单
     */
    void settle(OrdersSubmitDTO request, List<ShoppingCart> cart, AddressBook address, Orders order);

    /**
     * 批量补充本店已查询的订单明细。
     * @param orders 本次返回的订单
     */
    void attachFees(List<OrderVO> orders);
}
