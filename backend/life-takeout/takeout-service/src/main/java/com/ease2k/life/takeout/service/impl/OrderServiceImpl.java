package com.ease2k.life.takeout.service.impl;

import org.springframework.beans.factory.annotation.Autowired;
import com.ease2k.life.takeout.service.OrderCoupon;
import com.ease2k.life.takeout.service.StoreCheckout;
import com.ease2k.life.takeout.service.OrderStock;
import com.ease2k.life.takeout.exception.CouponException;
import com.ease2k.life.takeout.constant.CouponMessageConstant;
import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.dto.OrdersPageQueryDTO;
import com.ease2k.life.takeout.dto.OrdersSubmitDTO;
import com.ease2k.life.takeout.entity.AddressBook;
import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.constant.ShopStatusMessageConstant;
import com.ease2k.life.takeout.exception.ShopStatusException;
import com.ease2k.life.takeout.entity.Notification;
import com.ease2k.life.takeout.entity.OrderDetail;
import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.entity.ShoppingCart;
import com.ease2k.life.takeout.constant.OrderDeliveryMessageConstant;
import com.ease2k.life.takeout.exception.OrderDeliveryException;
import com.ease2k.life.takeout.exception.OrderBusinessException;
import com.ease2k.life.takeout.mapper.AddressBookMapper;
import com.ease2k.life.takeout.mapper.OrderDetailMapper;
import com.ease2k.life.takeout.mapper.OrderMapper;
import com.ease2k.life.takeout.mapper.ShoppingCartMapper;
import com.ease2k.life.takeout.result.PageResult;
import com.ease2k.life.takeout.service.NotificationService;
import com.ease2k.life.takeout.service.OrderPricingService;
import com.ease2k.life.takeout.service.OrderQueryService;
import com.ease2k.life.takeout.service.OrderReminderService;
import com.ease2k.life.takeout.service.OrderService;
import com.ease2k.life.takeout.vo.OrderStatisticsVO;
import com.ease2k.life.takeout.vo.OrderFees;
import com.ease2k.life.takeout.vo.OrderQuoteVO;
import com.ease2k.life.takeout.vo.OrderSubmitVO;
import com.ease2k.life.takeout.vo.OrderVO;
import com.ease2k.life.takeout.messaging.OrderMessages;
import com.ease2k.life.takeout.messaging.OrderEventService;
import com.ease2k.life.takeout.websocket.OrderNotice;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 负责订单创建、支付及状态流转，对外保留统一订单接口。
 */
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final long IMMEDIATE_ORDER_TIMEOUT_MINUTES = 90;
    private static final long RESERVED_ORDER_TIMEOUT_MINUTES = 60;
    private static final int MAX_ADMIN_ORDER_REASON_LENGTH = 255;
    // 独立外卖版沿用原结算标准，单位均为分。
    private static final long STANDALONE_DELIVERY_FEE = 600;
    private static final long STANDALONE_PACKING_FEE_PER_ITEM = 100;

    // 独立外卖服务没有点评券，收到选券请求时拒绝按原价下单。
    @Autowired(required = false)
    private OrderCoupon coupons;

    // 独立外卖没有门店库存表，沿用原有下单流程。
    @Autowired(required = false)
    private OrderStock stock;

    // 联合部署时试算和提交使用同一门店规则。
    @Autowired(required = false)
    private StoreCheckout checkout;

    private final OrderMapper orderMapper;
    private final OrderDetailMapper orderDetailMapper;
    private final AddressBookMapper addressBookMapper;
    private final ShoppingCartMapper shoppingCartMapper;
    private final OrderMessages orderMessages;
    private final OrderEventService orderEventService;
    private final NotificationService notificationService;
    private final OrderPricingService pricingService;
    private final OrderQueryService queryService;
    private final OrderReminderService reminderService;

    /**
     * 联合部署复用 Life 门店规则，独立外卖按原固定费用试算。
     * @param request 地址及配送选项
     * @return 服务端费用和当前购物袋确认标识
     * @throws OrderBusinessException 地址或购物袋无效
     * @throws CouponException 独立外卖收到不可用券
     * @throws OrderDeliveryException 配送方式无效或预约时间已过
     */
    @Override
    @Transactional(readOnly = true)
    public OrderQuoteVO quoteOrder(OrdersSubmitDTO request) {
        Long shop = MerchantScope.current();
        if (checkout != null && shop != null) {
            return checkout.preview(request);
        }
        Long userId = BaseContext.requireCurrentId();
        Long addressId = request.getAddressBookId();
        if (addressId == null || addressId <= 0) {
            throw new OrderBusinessException(MessageConstant.ADDRESS_BOOK_IS_NULL);
        }
        AddressBook address = addressBookMapper.getById(addressId, userId);
        if (address == null) {
            throw new OrderBusinessException(MessageConstant.ADDRESS_BOOK_IS_NULL);
        }
        List<ShoppingCart> cart = shoppingCartMapper.listByUserId(userId);
        if (cart.isEmpty()) {
            throw new OrderBusinessException(MessageConstant.SHOPPING_CART_IS_NULL);
        }

        if (request.getCouponId() != null) {
            throw new CouponException(CouponMessageConstant.UNAVAILABLE);
        }
        // 独立外卖保留原固定费用，同时复用正式下单的商品和规格校验。
        validateQuoteDelivery(request);
        Orders order = new Orders();
        pricingService.calculateOrderAmount(cart, order);
        long packing = Math.multiplyExact((long) order.getPackAmount(), STANDALONE_PACKING_FEE_PER_ITEM);
        long total = order.getAmount().movePointRight(2).longValueExact();
        long goods = total - STANDALONE_DELIVERY_FEE - packing;
        var fees = new OrderFees(goods, STANDALONE_DELIVERY_FEE, packing, 0, total);
        var key = new StringBuilder().append(addressId).append(':').append(request.getDeliveryStatus())
                .append(':').append(request.getEstimatedDeliveryTime()).append(':').append(total);
        for (var item : cart) {
            key.append('/').append(item.getId()).append(':').append(item.getNumber()).append(':').append(item.getAmount());
        }
        return new OrderQuoteVO(fees, key.toString());
    }

    /**
     * 独立版试算沿用下单时的配送方式边界。
     * @param request 配送选项
     * @throws OrderDeliveryException 配送方式非法或预约时间不在未来
     */
    private void validateQuoteDelivery(OrdersSubmitDTO request) {
        Integer mode = request.getDeliveryStatus();
        if (mode != null && !Orders.DELIVERY_IMMEDIATE.equals(mode)
                && !Orders.DELIVERY_RESERVED.equals(mode)) {
            throw new OrderDeliveryException(OrderDeliveryMessageConstant.INVALID_MODE);
        }
        if (Orders.DELIVERY_RESERVED.equals(mode) && (request.getEstimatedDeliveryTime() == null
                || !request.getEstimatedDeliveryTime().isAfter(LocalDateTime.now(BUSINESS_ZONE)))) {
            throw new OrderDeliveryException(OrderDeliveryMessageConstant.INVALID_TIME);
        }
    }

    /**
     * 按当前菜单计价，锁券、扣库存与订单同事务提交。
     * @param ordersSubmitDTO 包含地址和可选券编号的下单信息
     * @return 订单号和应付金额
     * @throws CouponException 选中的券不可使用
     * @throws OrderDeliveryException 配送方式无效或预约时间不晚于下单时间
     */
    @Override
    @Transactional
    public OrderSubmitVO submitOrder(OrdersSubmitDTO ordersSubmitDTO) {
        Long userId = BaseContext.requireCurrentId();
        // 请求可能在拦截器放行后遇到平台停用，必须在订单事务内复核。
        Long shop = MerchantScope.current();
        if (shop != null && !Boolean.TRUE.equals(orderMapper.lockMerchant(shop))) {
            throw new ShopStatusException(ShopStatusMessageConstant.CLOSED);
        }
        // 查询前校验请求 ID，按用户归属查询成功后无需再次检查主键。
        Long addressBookId = ordersSubmitDTO.getAddressBookId();
        if (addressBookId == null || addressBookId <= 0) {
            throw new OrderBusinessException(MessageConstant.ADDRESS_BOOK_IS_NULL);
        }
        AddressBook addressBook = addressBookMapper.getById(addressBookId, userId);
        if (addressBook == null) {
            throw new OrderBusinessException(MessageConstant.ADDRESS_BOOK_IS_NULL);
        }

        // 锁定本次下单的购物车条目，防止重复提交使用同一批商品
        List<ShoppingCart> shoppingCartList = shoppingCartMapper.listByUserIdForUpdate(userId);
        // Mapper 无匹配条目时返回空列表，此时拒绝下单。
        if (shoppingCartList.isEmpty()) {
            throw new OrderBusinessException(MessageConstant.SHOPPING_CART_IS_NULL);
        }

        // 跳过客户端提交的总金额和打包费，按结算时的菜单价格统一计算
        Orders orders = new Orders();
        BeanUtils.copyProperties(ordersSubmitDTO, orders, "amount", "packAmount");
        boolean unified = checkout != null && shop != null;
        var subtotal = unified ? null : pricingService.calculateOrderAmount(shoppingCartList, orders);
        LocalDateTime submittedAt = LocalDateTime.now(BUSINESS_ZONE);
        // 对齐 DATETIME 秒精度，避免进位到下一秒或次日，导致即时统计漏单。
        orders.setOrderTime(submittedAt.withNano(0));
        // 旧请求未指定方式时按立即配送处理，避免订单无法命中任何超时规则。
        if (orders.getDeliveryStatus() == null) {
            orders.setDeliveryStatus(Orders.DELIVERY_IMMEDIATE);
        } else if (Orders.DELIVERY_RESERVED.equals(orders.getDeliveryStatus())) {
            // 等待购物车锁期间预约时间可能已过，按未截断的实际时间复核。
            if (orders.getEstimatedDeliveryTime() == null
                    || !orders.getEstimatedDeliveryTime().isAfter(submittedAt)) {
                throw new OrderDeliveryException(OrderDeliveryMessageConstant.INVALID_TIME);
            }
        } else if (!Orders.DELIVERY_IMMEDIATE.equals(orders.getDeliveryStatus())) {
            throw new OrderDeliveryException(OrderDeliveryMessageConstant.INVALID_MODE);
        }
        orders.setPayMethod(Orders.SIMULATED_PAYMENT);
        orders.setPayStatus(Orders.UN_PAID);
        orders.setStatus(Orders.PENDING_PAYMENT);
        orders.setNumber(UUID.randomUUID().toString().replace("-", ""));
        orders.setPhone(addressBook.getPhone());
        orders.setConsignee(addressBook.getConsignee());
        orders.setAddress(Stream.of(addressBook.getProvinceName(), addressBook.getCityName(),
                        addressBook.getDistrictName(), addressBook.getDetail())
                .filter(StringUtils::hasText)
                .collect(Collectors.joining("")));
        orders.setUserId(userId);

        if (unified) {
            checkout.settle(ordersSubmitDTO, shoppingCartList, addressBook, orders);
        } else {
            Long couponId = ordersSubmitDTO.getCouponId();
            if (couponId != null) {
                if (coupons == null) {
                    throw new CouponException(CouponMessageConstant.UNAVAILABLE);
                }
                var discount = coupons.reserve(couponId, orders.getNumber(), subtotal);
                orders.setAmount(orders.getAmount().subtract(discount));
            }
        }
        orderMapper.insert(orders);
        // 使用数据库生成的订单 ID，明细写入失败时超时任务一起回滚。
        orderMessages.created(orders);

        List<OrderDetail> orderDetailList = new ArrayList<>(shoppingCartList.size());


        //向订单明细插入多条数据
        for (ShoppingCart cart : shoppingCartList) {
            OrderDetail orderDetail = new OrderDetail();
            BeanUtils.copyProperties(cart, orderDetail, "id");
            orderDetail.setOrderId(orders.getId());
            orderDetailList.add(orderDetail);
        }
        // 尽量晚地获取库存锁，缺货时连同订单、用券和消息任务一起回滚。
        if (shop != null && stock != null) stock.check(shop, orderDetailList);
        orderDetailMapper.insertBatch(orderDetailList);
        orderEventService.record(orders, "ORDER_CREATED", null, orders.getOrderTime());

        // 订单明细写入后，清理本次下单的购物车条目
        List<Long> cartIds = shoppingCartList.stream().map(ShoppingCart::getId).toList();
        shoppingCartMapper.deleteByUserIdAndIds(userId, cartIds);

        //返回订单提交结果
        return OrderSubmitVO.builder()
                .id(orders.getId())
                .orderNumber(orders.getNumber())
                .orderAmount(orders.getAmount())
                .orderTime(orders.getOrderTime())
                .build();
    }

    /**
     * 模拟支付
     * @param orderNumber 订单号
     * @throws OrderBusinessException 支付订单不存在、状态无效或已超时
     */
    @Override
    @Transactional
    public void simulatePayment(String orderNumber) {
        Long userId = BaseContext.requireCurrentId();
        if (!StringUtils.hasText(orderNumber)) {
            throw new OrderBusinessException(MessageConstant.ORDER_NOT_FOUND);
        }

        Orders order = orderMapper.findForPayment(orderNumber, userId);
        if (order == null) {
            throw new OrderBusinessException(MessageConstant.ORDER_NOT_FOUND);
        }
        if (Orders.PAID.equals(order.getPayStatus())
                && Orders.SIMULATED_PAYMENT.equals(order.getPayMethod())
                && !Orders.CANCELLED.equals(order.getStatus())) {
            return;
        }
        if (!OrderTransition.PAY.accepts(order)
                || order.getOrderTime() == null) {
            throw new OrderBusinessException(MessageConstant.ORDER_STATUS_ERROR);
        }

        LocalDateTime checkoutTime = LocalDateTime.now(BUSINESS_ZONE);
        if (!checkoutTime.isBefore(order.getOrderTime().plus(OrderMessages.PAYMENT_WINDOW))) {
            throw new OrderBusinessException(MessageConstant.ORDER_PAYMENT_EXPIRED);
        }

        order.setStatus(OrderTransition.PAY.to);
        order.setPayStatus(Orders.PAID);
        order.setPayMethod(Orders.SIMULATED_PAYMENT);
        order.setCheckoutTime(checkoutTime);
        orderMapper.updatePayment(order);
        orderEventService.record(order, "ORDER_PAID", Orders.PENDING_PAYMENT, checkoutTime);
        OrderNotice notice = OrderNotice.newOrder(order, orderNumber);
        notificationService.record(Notification.NEW_ORDER, order.getId(), notice.content(), checkoutTime);
        // 在支付或催单事务中写入任务，关闭 RabbitMQ 时保留本地通知。
        orderMessages.notifyMerchant(notice);
    }

    /**
     * 查询当前用户的历史订单。
     * @param page 页码
     * @param pageSize 每页条数
     * @param status 可选订单状态
     * @return 顾客订单分页
     */
    @Override
    public PageResult historyOrders(int page, int pageSize, Integer status) {
        return queryService.historyOrders(page, pageSize, status);
    }

    /**
     * 按管理端筛选条件查询订单。
     * @param query 本店筛选条件
     * @return 管理端订单分页
     */
    @Override
    public PageResult adminOrderSearch(OrdersPageQueryDTO query) {
        return queryService.adminOrderSearch(query);
    }

    /**
     * 查询管理端待处理订单统计。
     * @return 各状态订单数
     */
    @Override
    public OrderStatisticsVO adminOrderStatistics() {
        return queryService.adminOrderStatistics();
    }

    /**
     * 查询当前用户的订单详情。
     * @param id 订单编号
     * @return 本人订单明细
     */
    @Override
    public OrderVO orderDetail(Long id) {
        return queryService.orderDetail(id);
    }

    /**
     * 查询管理端订单详情。
     * @param id 订单编号
     * @return 本店订单明细
     */
    @Override
    public OrderVO adminOrderDetail(Long id) {
        return queryService.adminOrderDetail(id);
    }

    /**
     * 由催单服务统一处理行锁、限频与回滚补偿。
     * @param id 订单编号
     */
    @Override
    public void remindOrder(Long id) {
        reminderService.remindOrder(id);
    }

    /**
     * 自动完成超过配送时限的订单
     */
    @Override
    @Transactional
    public int completeOverdueDeliveryOrders() {
        LocalDateTime now = LocalDateTime.now(BUSINESS_ZONE);
        LocalDateTime immediateCutoff = now.minusMinutes(IMMEDIATE_ORDER_TIMEOUT_MINUTES);
        LocalDateTime reservationCutoff = now.minusMinutes(RESERVED_ORDER_TIMEOUT_MINUTES);
        // 无需发布事件时保留单条批量更新，避免逐单读写。
        if (!orderEventService.enabled()) {
            return orderMapper.completeOverdueDeliveryOrders(now, immediateCutoff, reservationCutoff);
        }
        int completed = 0;
        List<Orders> overdue;
        do {
            overdue = orderMapper.findOverdueDeliveryOrders(immediateCutoff, reservationCutoff, 100);
            for (Orders order : overdue) {
                if (orderMapper.completeOverdueDeliveryOrder(order.getId(), now, immediateCutoff,
                        reservationCutoff) == 1) {
                    order.setStatus(Orders.COMPLETED);
                    order.setDeliveryTime(now);
                    orderEventService.record(order, "ORDER_COMPLETED", Orders.DELIVERY_IN_PROGRESS, now);
                    completed++;
                }
            }
        } while (overdue.size() == 100);
        return completed;
    }

    /**
     * 行锁保证 Rabbit 超时消费者与补偿扫描只会有一方完成取消。
     * @return 本轮取消数量
     */
    @Override
    @Transactional
    public int cancelOverdueUnpaidOrders() {
        LocalDateTime now = LocalDateTime.now(BUSINESS_ZONE);
        LocalDateTime cutoff = now.minus(OrderMessages.PAYMENT_WINDOW);
        boolean events = orderEventService.enabled();
        if (!events && stock == null) return orderMapper.cancelUnpaidOrders(cutoff, now);
        // 只更新已锁定的订单，避免批量 SQL 额外命中新到期或被跳过的记录。
        var overdue = orderMapper.findOverdueUnpaidOrders(cutoff, TIMEOUT_BATCH_SIZE);
        if (overdue.isEmpty()) return 0;
        if (stock != null) {
            if (overdue.size() == 1) stock.lockForReturn(overdue.getFirst().getId());
            else stock.lockForReturn(overdue.stream().map(Orders::getId).toList());
        }
        int cancelled = 0;
        for (Orders order : overdue) {
            if (orderMapper.cancelUnpaidOrder(order.getId(), cutoff, now) != 1) continue;
            cancelled++;
            if (events) {
                order.setStatus(Orders.CANCELLED);
                order.setCancelReason("订单超时自动取消");
                order.setCancelTime(now);
                orderEventService.record(order, "ORDER_CANCELLED", Orders.PENDING_PAYMENT, now);
            }
        }
        return cancelled;
    }

    /**
     * 管理端接单，将已支付且待接单的订单转为待派送。
     * @param id 订单主键
     * @throws OrderBusinessException 订单不存在或尚未付款等状态不允许接单
     */
    @Override
    @Transactional
    public void adminConfirmOrder(Long id) {
        validateAdminOrderId(id);
        if (orderMapper.confirmPaidOrder(id) > 0) {
            // 条件更新成功后才读取事件快照，重复接单不发消息。
            if (orderEventService.enabled()) {
                orderEventService.record(orderMapper.findById(id), "ORDER_CONFIRMED", Orders.TO_BE_CONFIRMED,
                        LocalDateTime.now(BUSINESS_ZONE));
            }
            return;
        }

        Orders order = orderMapper.findById(id);
        if (order == null) {
            throw new OrderBusinessException(MessageConstant.ORDER_NOT_FOUND);
        }
        // 同一笔订单已被接单时，重复请求可以直接返回成功。
        if (OrderTransition.CONFIRM.to.equals(order.getStatus()) && Orders.PAID.equals(order.getPayStatus())) {
            return;
        }
        throw new OrderBusinessException(MessageConstant.ORDER_CONFIRM_NOT_ALLOWED);
    }

    /**
     * 管理端派送订单，将已接单的订单转为派送中。
     * @param id 订单主键
     * @throws OrderBusinessException 订单不存在或不可派送
     */
    @Override
    @Transactional
    public void adminDeliverOrder(Long id) {
        advancePaidDeliveryOrder(id, OrderTransition.DISPATCH,
                MessageConstant.ORDER_DELIVER_NOT_ALLOWED);
    }

    /**
     * 管理端完成订单，将派送中的订单转为已完成。
     * @param id 订单主键
     * @throws OrderBusinessException 订单不存在或不可完成
     */
    @Override
    @Transactional
    public void adminCompleteOrder(Long id) {
        advancePaidDeliveryOrder(id, OrderTransition.COMPLETE,
                MessageConstant.ORDER_COMPLETE_NOT_ALLOWED);
    }

    /**
     * 管理端拒绝待接单订单，已支付的模拟订单同时退款。
     * @param id 订单主键
     * @param rejectionReason 拒单原因
     * @throws OrderBusinessException 原因无效、订单不可拒绝或渠道不支持退款
     */
    @Override
    @Transactional
    public void adminRejectOrder(Long id, String rejectionReason) {
        String reason = validateAdminOrderReason(rejectionReason, "拒单");
        Orders order = requireAdminOrderForUpdate(id);
        if (Orders.CANCELLED.equals(order.getStatus()) && StringUtils.hasText(order.getRejectionReason())) {
            return;
        }
        if (!OrderTransition.CANCEL_WAITING.accepts(order)) {
            throw new OrderBusinessException(MessageConstant.ORDER_REJECT_NOT_ALLOWED);
        }
        order.setRejectionReason(reason);
        finishAdminCancellation(order);
        orderEventService.record(order, "ORDER_REJECTED", Orders.TO_BE_CONFIRMED, order.getCancelTime());
    }

    /**
     * 商家可取消未支付、已接单或派送中的订单。
     * @param id 订单主键
     * @param cancelReason 取消原因
     * @throws OrderBusinessException 原因无效、订单不可取消或渠道不支持退款
     */
    @Override
    @Transactional
    public void adminCancelOrder(Long id, String cancelReason) {
        String reason = validateAdminOrderReason(cancelReason, "取消");
        Orders order = requireAdminOrderForUpdate(id);
        Integer status = order.getStatus();
        if (Orders.CANCELLED.equals(status)) {
            return;
        }

        if (!OrderTransition.CANCEL_UNPAID.accepts(order) && !OrderTransition.CANCEL_CONFIRMED.accepts(order)
                && !OrderTransition.CANCEL_DELIVERY.accepts(order)) {
            throw new OrderBusinessException(MessageConstant.ORDER_ADMIN_CANCEL_NOT_ALLOWED);
        }
        order.setCancelReason(reason);
        finishAdminCancellation(order);
        orderEventService.record(order, "ORDER_CANCELLED", status, order.getCancelTime());
    }

    /**
     * 商家派送和完成共用行锁，已到达目标状态时不重复发送事件。
     * @param id 订单 ID
     * @param transition 本次履约动作
     * @param errorMessage 错误提示信息
     * @throws OrderBusinessException 订单不存在、未支付或不允许跳转
     */
    private void advancePaidDeliveryOrder(Long id, OrderTransition transition, String errorMessage) {
        Integer nextStatus = transition.to;
        Orders order = requireAdminOrderForUpdate(id);
        if (!Orders.PAID.equals(order.getPayStatus())) {
            throw new OrderBusinessException(errorMessage);
        }
        if (nextStatus.equals(order.getStatus())) {
            return;
        }
        if (!transition.accepts(order)) {
            throw new OrderBusinessException(errorMessage);
        }

        order.setStatus(nextStatus);
        if (Orders.COMPLETED.equals(nextStatus) && order.getDeliveryTime() == null) {
            order.setDeliveryTime(LocalDateTime.now(BUSINESS_ZONE));
        }
        orderMapper.updateAdminDeliveryState(order);
        String eventType = Orders.DELIVERY_IN_PROGRESS.equals(nextStatus)
                ? "ORDER_DELIVERING" : "ORDER_COMPLETED";
        orderEventService.record(order, eventType, transition.from, LocalDateTime.now(BUSINESS_ZONE));
    }

    /**
     * 完成管理端订单取消操作。
     * @param order 订单对象
     */
    private void finishAdminCancellation(Orders order) {
        if (Orders.PAID.equals(order.getPayStatus())) {
            if (!Orders.SIMULATED_PAYMENT.equals(order.getPayMethod())) {
                throw new OrderBusinessException(MessageConstant.ORDER_REFUND_NOT_SUPPORTED);
            }
            order.setPayStatus(Orders.REFUND);
        }

        // 与下单保持相同的库存锁序，再触发回补。
        if (stock != null) stock.lockForReturn(order.getId());
        order.setStatus(Orders.CANCELLED);
        order.setCancelTime(LocalDateTime.now(BUSINESS_ZONE));
        orderMapper.updateAdminCancellation(order);
    }

    /**
     * 获取管理端订单对象，并加锁。
     * @param id 订单 ID
     * @return 订单对象
     */
    private Orders requireAdminOrderForUpdate(Long id) {
        validateAdminOrderId(id);
        Orders order = orderMapper.findByIdForUpdate(id);
        if (order == null) {
            throw new OrderBusinessException(MessageConstant.ORDER_NOT_FOUND);
        }
        return order;
    }

    /**
     * 验证管理端订单 ID。
     * @param id 订单 ID
     */
    private void validateAdminOrderId(Long id) {
        if (id == null || id <= 0) {
            throw new OrderBusinessException(MessageConstant.ORDER_ID_INVALID);
        }
    }

    /**
     * 校验管理端订单操作原因，拒单和取消共用提示模板。
     * @param reason 原因
     * @param action 操作类型（如“拒单”、“取消”）
     * @return 去除首尾空格后的原因
     */
    private String validateAdminOrderReason(String reason, String action) {
        if (!StringUtils.hasText(reason)) {
            throw new OrderBusinessException(MessageConstant.ORDER_REASON_REQUIRED.formatted(action));
        }
        String trimmedReason = reason.strip();
        if (trimmedReason.length() > MAX_ADMIN_ORDER_REASON_LENGTH) {
            throw new OrderBusinessException(String.format(
                    Locale.ROOT, MessageConstant.ORDER_REASON_TOO_LONG, action, MAX_ADMIN_ORDER_REASON_LENGTH));
        }
        return trimmedReason;
    }

    /**
     * 取消订单
     * @param id 订单主键
     * @throws OrderBusinessException 订单不属于顾客或当前状态不可取消
     */
    @Override
    @Transactional
    public void cancelOrder(Long id) {
        Orders order = queryService.requireOrder(id, BaseContext.requireCurrentId(), true);
        if (Orders.CANCELLED.equals(order.getStatus())) {
            return;
        }
        // 退款会修改支付状态，先保存取消前的订单状态。
        Integer previousStatus = order.getStatus();

        if (OrderTransition.CANCEL_WAITING.accepts(order)
                && Orders.SIMULATED_PAYMENT.equals(order.getPayMethod())) {
            order.setPayStatus(Orders.REFUND);
        } else if (!OrderTransition.CANCEL_UNPAID.accepts(order)) {
            throw new OrderBusinessException(MessageConstant.ORDER_USER_CANCEL_NOT_ALLOWED);
        }

        // 与下单保持相同的库存锁序，再触发回补。
        if (stock != null) stock.lockForReturn(order.getId());
        order.setStatus(Orders.CANCELLED);
        order.setCancelReason("用户取消");
        order.setCancelTime(LocalDateTime.now(BUSINESS_ZONE));
        orderMapper.updateCancellation(order);
        orderEventService.record(order, "ORDER_CANCELLED", previousStatus, order.getCancelTime());
    }

    /**
     * 按当前菜单校验历史商品并重新加入购物车
     * @param id 订单 ID
     */
    @Override
    @Transactional
    public void repeatOrder(Long id) {
        Long userId = BaseContext.requireCurrentId();
        Orders order = queryService.requireOrder(id, userId, false);
        List<OrderDetail> details = orderDetailMapper.listByOrderIds(List.of(order.getId()));
        if (details.isEmpty()) {
            throw new OrderBusinessException(MessageConstant.ORDER_REPEAT_EMPTY);
        }

        // 再来一单与首次加购使用相同业务时区，避免服务器默认时区影响排序。
        LocalDateTime createTime = LocalDateTime.now(BUSINESS_ZONE);
        List<ShoppingCart> items = new ArrayList<>(details.size());
        for (OrderDetail detail : details) {
            ShoppingCart item = new ShoppingCart();
            BeanUtils.copyProperties(detail, item, "id");
            item.setUserId(userId);
            item.setCreateTime(createTime);
            items.add(item);
        }

        // 与下单保持相同的加锁顺序，所有规格校验通过后才替换原购物袋。
        shoppingCartMapper.listByUserIdForUpdate(userId);
        pricingService.refreshItems(items);

        shoppingCartMapper.DeleteByUserId(userId);
        shoppingCartMapper.insertBatch(items);
    }
}
