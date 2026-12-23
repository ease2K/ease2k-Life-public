package com.ease2k.life.server;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.constant.CouponMessageConstant;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.exception.CouponException;
import com.ease2k.life.marketing.DeliveryCouponService;
import com.ease2k.life.takeout.service.OrderCoupon;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 仅从已认证的外卖上下文读取顾客和门店，保持原有用券错误响应。
 */
@Service
@RequiredArgsConstructor
public class DeliveryCoupons implements OrderCoupon {
    private final DeliveryCouponService coupons;

    /**
     * 沿用点评端的活动列表和个人券包入口。
     * @param shop 门店编号，空表示个人券包
     * @param user 点评用户编号，游客为空
     * @return 活动及领券状态
     */
    public List<Map<String, Object>> offers(Long shop, Long user) {
        return coupons.offers(shop, user);
    }

    /**
     * 通过点评身份领取外卖券。
     * @param id 活动编号
     * @param user 点评用户编号
     * @throws com.ease2k.life.marketing.exception.VoucherException 活动不可领取
     */
    public void claim(long id, long user) {
        coupons.claim(id, user);
    }

    /**
     * 查询当前顾客在本店可用的券。
     * @return 活动与金额，单位分
     */
    public List<Map<String, Object>> available() {
        return coupons.available(BaseContext.requireCurrentId(), MerchantScope.current());
    }

    /**
     * 在下单事务中锁券，失败时抛出外卖异常让订单一起回滚。
     * @param couponId 活动编号
     * @param number 服务端订单号
     * @param subtotal 商品小计，单位元
     * @return 抵扣金额，单位元
     * @throws CouponException 券不可用或未达到门槛
     */
    @Override
    @Transactional(transactionManager = "transactionManager", propagation = Propagation.MANDATORY)
    public BigDecimal reserve(long couponId, String number, BigDecimal subtotal) {
        var result = coupons.reserve(BaseContext.requireCurrentId(), MerchantScope.current(),
                couponId, number, subtotal);
        return switch (result) {
            case DeliveryCouponService.Discount discount -> discount.amount();
            case DeliveryCouponService.Rejection.UNAVAILABLE -> throw new CouponException(CouponMessageConstant.UNAVAILABLE);
            case DeliveryCouponService.Rejection.MINIMUM -> throw new CouponException(CouponMessageConstant.MINIMUM);
        };
    }
}
