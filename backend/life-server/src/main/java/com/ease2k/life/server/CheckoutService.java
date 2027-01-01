package com.ease2k.life.server;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.server.constant.CheckoutMessageConstant;
import com.ease2k.life.takeout.constant.CouponMessageConstant;
import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.constant.OrderDeliveryMessageConstant;
import com.ease2k.life.takeout.dto.OrdersSubmitDTO;
import com.ease2k.life.takeout.entity.AddressBook;
import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.entity.ShoppingCart;
import com.ease2k.life.server.exception.CheckoutException;
import com.ease2k.life.takeout.exception.CouponException;
import com.ease2k.life.takeout.exception.OrderBusinessException;
import com.ease2k.life.takeout.exception.OrderDeliveryException;
import com.ease2k.life.takeout.service.AddressBookService;
import com.ease2k.life.takeout.service.ShoppingCartService;
import com.ease2k.life.takeout.service.OrderPricingService;
import com.ease2k.life.takeout.service.StoreCheckout;
import com.ease2k.life.takeout.vo.OrderFees;
import com.ease2k.life.takeout.vo.OrderQuoteVO;
import com.ease2k.life.takeout.vo.OrderVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 只读试算与事务下单共用同一套费用、时段和区域判断。
 */
@Service
@RequiredArgsConstructor
public class CheckoutService implements StoreCheckout {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final StoreSettings settings;
    private final OrderPricingService pricing;
    private final DeliveryCoupons coupons;
    private final AddressBookService addresses;
    private final ShoppingCartService carts;

    /**
     * 判断手动开店后是否允许接单。
     * @param shop 当前门店
     * @return 营业时段判断
     */
    @Override
    public boolean inHours(long shop) {
        return settings.read(shop).includes(LocalDateTime.now(ZONE).toLocalTime());
    }

    /**
     * 使用当前顾客购物袋和地址试算，不锁券、不预留库存。
     * @param request 地址、预约时间和选券信息
     * @return 试算结果
     * @throws OrderBusinessException 购物袋、地址或预约参数无效
     * @throws CouponException 券不可用或未达门槛
     * @throws CheckoutException 不符合门店配送规则
     */
    @Transactional(transactionManager = "transactionManager", readOnly = true)
    public OrderQuoteVO preview(OrdersSubmitDTO request) {
        var address = request.getAddressBookId() == null ? null : addresses.getById(request.getAddressBookId());
        if (address == null) throw new OrderBusinessException(MessageConstant.ADDRESS_BOOK_IS_NULL);
        var cart = carts.showShoppingCart().stream()
                .sorted(java.util.Comparator.comparing(ShoppingCart::getId)).toList();
        if (cart.isEmpty()) throw new OrderBusinessException(MessageConstant.SHOPPING_CART_IS_NULL);
        var result = calculate(request, cart, address, new Orders(), false);
        return new OrderQuoteVO(result.fees(), result.quoteKey());
    }

    /**
     * 复算不一致时抛出异常，与已锁定的券一起回滚。
     * @param request 提交请求
     * @param cart 已锁定的购物袋
     * @param address 顾客地址
     * @param order 待保存订单
     * @throws CouponException 券不可用或未达门槛
     * @throws CheckoutException 试算已失效或门店不接单
     */
    @Override
    public void settle(OrdersSubmitDTO request, List<ShoppingCart> cart, AddressBook address, Orders order) {
        var quote = calculate(request, cart, address, order, true);
        if (request.getQuoteKey() != null && !request.getQuoteKey().equals(quote.quoteKey())) {
            throw new CheckoutException(CheckoutMessageConstant.CHANGED);
        }
    }

    /**
     * 下单时按当前规则复核，旧客户端也必须满足起送、区域和时段要求。
     * @param request 结算输入
     * @param cart 商品明细
     * @param address 已校验归属的地址
     * @param order 接收应付金额的订单
     * @param submit 是否在下单事务内
     * @return 可供确认的费用
     * @throws CheckoutException 门店规则不满足
     * @throws OrderDeliveryException 预约无效
     * @throws CouponException 优惠券不可用
     */
    private OrderQuoteVO calculate(OrdersSubmitDTO request, List<ShoppingCart> cart, AddressBook address,
                                   Orders order, boolean submit) {
        long shop = MerchantScope.current();
        var rules = settings.read(shop);
        var subtotal = pricing.calculateOrderAmount(cart, order, BigDecimal.valueOf(rules.delivery(), 2), rules.packing());
        var now = LocalDateTime.now(ZONE);
        var mode = request.getDeliveryStatus();
        var reserved = Orders.DELIVERY_RESERVED.equals(mode);
        if (mode != null && !reserved && !Orders.DELIVERY_IMMEDIATE.equals(mode)) {
            throw new OrderDeliveryException(OrderDeliveryMessageConstant.INVALID_MODE);
        }
        var time = reserved ? request.getEstimatedDeliveryTime() : null;
        if (reserved && (time == null || !time.isAfter(now))) {
            throw new OrderDeliveryException(OrderDeliveryMessageConstant.INVALID_TIME);
        }
        if (!rules.includes(now.toLocalTime()) || (reserved && !rules.includes(time.toLocalTime()))) {
            throw new CheckoutException(CheckoutMessageConstant.HOURS);
        }
        if (!rules.delivers(address.getDistrictCode())) throw new CheckoutException(CheckoutMessageConstant.AREA);
        long goods = subtotal.movePointRight(2).longValueExact();
        if (goods < rules.minimum()) {
            throw new CheckoutException(CheckoutMessageConstant.MINIMUM.formatted(BigDecimal.valueOf(rules.minimum() - goods, 2)));
        }
        Long coupon = request.getCouponId();
        long discount = 0;
        if (coupon != null) {
            discount = submit ? coupons.reserve(coupon, order.getNumber(), subtotal).movePointRight(2).longValueExact()
                    : previewDiscount(coupon, goods);
        }
        order.setAmount(order.getAmount().subtract(BigDecimal.valueOf(discount, 2)));
        var fees = new OrderFees(goods, rules.delivery(), order.getPackAmount() * 100L, discount,
                order.getAmount().movePointRight(2).longValueExact());
        // 购物袋按主键排序，等价换菜或改数量也需要重新确认。
        var key = new StringBuilder().append(shop).append(':').append(rules.version()).append(':')
                .append(address.getId()).append(':').append(time).append(':').append(coupon).append(':').append(fees.total());
        for (var item : cart) {
            key.append('/').append(item.getId()).append(':').append(item.getNumber()).append(':').append(item.getAmount());
        }
        return new OrderQuoteVO(fees, key.toString());
    }

    /**
     * 查本人本店可用券，试算不改变领券状态。
     * @param id 活动编号
     * @param goods 商品小计，分
     * @return 可抵扣金额，分
     * @throws CouponException 券已失效或未达门槛
     */
    private long previewDiscount(long id, long goods) {
        for (var coupon : coupons.available()) {
            if (((Number) coupon.get("id")).longValue() != id) continue;
            if (goods < ((Number) coupon.get("minimum")).longValue()) {
                throw new CouponException(CouponMessageConstant.MINIMUM);
            }
            return ((Number) coupon.get("discount")).longValue();
        }
        throw new CouponException(CouponMessageConstant.UNAVAILABLE);
    }

    /**
     * 回填当前门店历史订单费用。
     * @param orders 已完成权限校验的订单
     */
    @Override
    public void attachFees(List<OrderVO> orders) {
        settings.attachFees(orders);
    }
}
