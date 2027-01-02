package com.ease2k.life.takeout.service.impl;

import org.springframework.beans.factory.annotation.Autowired;
import com.ease2k.life.takeout.service.OrderCoupon;
import com.ease2k.life.takeout.service.StoreCheckout;
import com.ease2k.life.takeout.service.OrderStock;
import com.ease2k.life.takeout.exception.CouponException;
import com.ease2k.life.takeout.constant.CouponMessageConstant;
import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.dto.OrdersSubmitDTO;
import com.ease2k.life.takeout.entity.AddressBook;
import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.constant.ShopStatusMessageConstant;
import com.ease2k.life.takeout.exception.ShopStatusException;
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
import com.ease2k.life.takeout.service.OrderPricingService;
import com.ease2k.life.takeout.service.OrderQueryService;
import com.ease2k.life.takeout.vo.OrderFees;
import com.ease2k.life.takeout.vo.OrderQuoteVO;
import com.ease2k.life.takeout.vo.OrderSubmitVO;
import com.ease2k.life.takeout.messaging.OrderMessages;
import com.ease2k.life.takeout.messaging.OrderEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 处理购物车试算、下单和复购，事务统一由订单服务入口开启。
 */
@Service
@RequiredArgsConstructor
class OrderCheckoutService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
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
    private final OrderPricingService pricingService;
    private final OrderQueryService queryService;

    /**
     * 联合部署复用 Life 门店规则，独立外卖按原固定费用试算。
     * @param request 地址及配送选项
     * @return 服务端费用和当前购物袋确认标识
     * @throws OrderBusinessException 地址或购物袋无效
     * @throws CouponException 独立外卖收到不可用券
     * @throws OrderDeliveryException 配送方式无效或预约时间已过
     */
    OrderQuoteVO quoteOrder(OrdersSubmitDTO request) {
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
    OrderSubmitVO submitOrder(OrdersSubmitDTO ordersSubmitDTO) {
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
     * 按当前菜单校验历史商品并重新加入购物车
     * @param id 订单 ID
     * @throws OrderBusinessException 原订单不可用或商品无法复购
     */
    void repeatOrder(Long id) {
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
