package com.ease2k.life.takeout.service;

import com.ease2k.life.takeout.dto.OrdersPageQueryDTO;
import com.ease2k.life.takeout.dto.OrdersSubmitDTO;
import com.ease2k.life.takeout.result.PageResult;
import com.ease2k.life.takeout.vo.OrderStatisticsVO;
import com.ease2k.life.takeout.vo.OrderQuoteVO;
import com.ease2k.life.takeout.vo.OrderSubmitVO;
import com.ease2k.life.takeout.vo.OrderVO;

public interface OrderService {

    /**
     * 按当前顾客地址、购物袋及部署对应的门店规则生成结算试算。
     * @param request 地址和配送选择
     * @return 服务端费用及提交复核标识
     */
    OrderQuoteVO quoteOrder(OrdersSubmitDTO request);

    /**
     * 订单提交
     * @param ordersSubmitDTO
     * @return
     */
    OrderSubmitVO submitOrder(OrdersSubmitDTO ordersSubmitDTO);

    /**
     * 模拟支付
     * @param orderNumber
     */
    void simulatePayment(String orderNumber);

    /**
     * 分页查询当前用户的历史订单
     * @param page
     * @param pageSize
     * @param status
     * @return
     */
    PageResult historyOrders(int page, int pageSize, Integer status);

    /**
     * 管理端按条件分页查询订单。
     */
    PageResult adminOrderSearch(OrdersPageQueryDTO query);

    /**
     * 统计当前待接单、待派送和派送中的订单数。
     */
    OrderStatisticsVO adminOrderStatistics();

    /**
     * 自动完成超过配送时限的订单
     */
    int completeOverdueDeliveryOrders();

    // 每次补偿事务最多预锁的订单数。
    int TIMEOUT_BATCH_SIZE = 100;

    /**
     * 补偿扫描遗漏的超时未支付订单，启用事件时逐笔记录。
     * @return 本次事务取消的数量
     */
    int cancelOverdueUnpaidOrders();

    /**
     * 查询订单详情
     * @param id
     * @return
     */
    OrderVO orderDetail(Long id);

    /**
     * 管理端查询订单详情
     */
    OrderVO adminOrderDetail(Long id);

    /**
     * 管理端接单，将已支付且待接单的订单转为待派送。
     */
    void adminConfirmOrder(Long id);

    /**
     * 管理端派送订单，将已接单的订单转为派送中。
     */
    void adminDeliverOrder(Long id);

    /**
     * 管理端完成订单，将派送中的订单转为已完成。
     */
    void adminCompleteOrder(Long id);

    /**
     * 管理端拒单，将已接单的订单转为已拒单。
     */
    void adminRejectOrder(Long id, String rejectionReason);

    /**
     * 管理端取消订单，将已接单的订单转为已取消。
     */
    void adminCancelOrder(Long id, String cancelReason);

    /**
     * 催促商家接单
     */
    void remindOrder(Long id);

    /**
     * 取消订单
     * @param id
     */
    void cancelOrder(Long id);

    /**
     * 再来一单
     * @param id
     */
    void repeatOrder(Long id);
}
