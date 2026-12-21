package com.ease2k.life.marketing;

import com.ease2k.life.user.CustomerIdentityService;
import com.ease2k.review.constant.VoucherMessageConstant;
import com.ease2k.review.exception.VoucherException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 点评领券与外卖用券共享外卖库，身份仅通过单点登录生成的 openid 关联。
 */
@Service
@RequiredArgsConstructor
public class DeliveryCouponService {
    /**
     * 锁券结果由订单适配器转为外卖业务响应，拒绝时尚未写入。
     */
    public sealed interface Reservation permits Discount, Rejection {}

    /**
     * 成功占用的优惠金额。
     * @param amount 仅抵扣商品小计，单位元
     */
    public record Discount(BigDecimal amount) implements Reservation {}

    /**
     * 区分不可用与未达门槛，沿用外卖端的两类提示。
     */
    public enum Rejection implements Reservation { UNAVAILABLE, MINIMUM }

    private final JdbcTemplate db;
    // 活动时间统一按北京时间判断，结束时刻不再接受锁券。
    private static final String ACTIVE = """
            m.enabled=1 AND c.starts<=UTC_TIMESTAMP()+INTERVAL 8 HOUR
            AND c.expires>UTC_TIMESTAMP()+INTERVAL 8 HOUR
            """;

    /**
     * 店铺展示有效活动，个人中心保留历史状态。
     * @param shop 门店编号，空表示个人中心
     * @param user 点评用户，游客为空
     * @return 以分计价的活动及当前用户领券状态
     */
    public List<Map<String, Object>> offers(Long shop, Long user) {
        String query = """
                SELECT c.id,c.merchant_id AS shopId,m.name,
                       COALESCE(a.minimum,c.minimum) AS minimum,COALESCE(a.discount,c.discount) AS discount,
                       DATE_FORMAT(c.expires,'%Y-%m-%d %H:%i') AS expires,
                       CASE WHEN a.state IS NULL THEN 'NEW'
                            WHEN a.state IN ('LOCKED','USED') THEN a.state
                            WHEN c.expires<=UTC_TIMESTAMP()+INTERVAL 8 HOUR THEN 'EXPIRED'
                            WHEN m.enabled=0 THEN 'DISABLED' ELSE a.state END AS state
                FROM life_coupon c JOIN life_merchant m ON m.shop_id=c.merchant_id
                LEFT JOIN life_coupon_claim a ON a.coupon_id=c.id AND a.review_user=?
                WHERE
                """;
        return shop == null
                ? db.queryForList(query + "a.review_user IS NOT NULL ORDER BY a.updated_at DESC", user)
                : db.queryForList(query + "c.merchant_id=? AND " + ACTIVE + " ORDER BY c.id", user, shop);
    }

    /**
     * 使用唯一键保证重复点击只产生一张券。
     * @param id 活动编号
     * @param user 点评用户
     * @throws VoucherException 活动不可领取
     */
    public void claim(long id, long user) {
        try {
            int rows = db.update("""
                    INSERT INTO life_coupon_claim(coupon_id,review_user,minimum,discount)
                    SELECT c.id,?,c.minimum,c.discount FROM life_coupon c
                    JOIN life_merchant m ON m.shop_id=c.merchant_id WHERE c.id=? AND
                    """ + ACTIVE, user, id);
            if (rows == 0) throw new VoucherException(VoucherMessageConstant.DELIVERY_UNAVAILABLE);
        } catch (org.springframework.dao.DuplicateKeyException alreadyClaimed) {
            // 同一账户重试领取视为成功，不覆盖已核销或锁定状态。
        }
    }

    /**
     * 只展示本店、本账户可用券，门槛由结算页预览并在提交时复核。
     * @param customer 已认证的外卖顾客编号
     * @param shop 已绑定的门店编号
     * @return 可用活动编号和金额（分）
     */
    public List<Map<String, Object>> available(long customer, Long shop) {
        return db.queryForList("""
                SELECT c.id,a.minimum,a.discount FROM life_coupon_claim a
                JOIN life_coupon c ON c.id=a.coupon_id JOIN life_merchant m ON m.shop_id=c.merchant_id
                JOIN user u ON u.openid=CONCAT(?,a.review_user)
                WHERE u.id=? AND c.merchant_id=? AND a.state IN ('AVAILABLE','RETURNED') AND
                """ + ACTIVE + " ORDER BY a.discount DESC", CustomerIdentityService.OPENID_PREFIX,
                customer, shop);
    }

    /**
     * 在订单事务中串行化同一张券的竞争，后续扣库存失败时一起回滚。
     * @param customer 已认证的外卖顾客编号
     * @param shop 已绑定的门店编号
     * @param couponId 活动编号
     * @param number 服务端订单号
     * @param subtotal 商品小计（元）
     * @return 锁券成功后的抵扣金额或未写入的拒绝原因
     * @throws org.springframework.transaction.IllegalTransactionStateException 当前没有外卖事务
     */
    @Transactional(transactionManager = "transactionManager", propagation = Propagation.MANDATORY)
    public Reservation reserve(long customer, Long shop, long couponId, String number, BigDecimal subtotal) {
        // 下单已持有门店共享锁。只排他锁定领券记录，避免并发用券时互相等待门店锁升级。
        var claims = db.queryForList("""
                SELECT a.review_user,a.minimum,a.discount FROM life_coupon_claim a
                JOIN life_coupon c ON c.id=a.coupon_id JOIN life_merchant m ON m.shop_id=c.merchant_id
                JOIN user u ON u.openid=CONCAT(?,a.review_user)
                WHERE u.id=? AND c.merchant_id=? AND c.id=? AND a.state IN ('AVAILABLE','RETURNED') AND
                """ + ACTIVE + " FOR UPDATE OF a FOR SHARE OF c, m, u", CustomerIdentityService.OPENID_PREFIX,
                customer, shop, couponId);
        if (claims.size() != 1) return Rejection.UNAVAILABLE;
        var claim = claims.getFirst();
        if (subtotal.movePointRight(2).compareTo(new BigDecimal(claim.get("minimum").toString())) < 0) {
            return Rejection.MINIMUM;
        }
        db.update("UPDATE life_coupon_claim SET state='LOCKED',order_number=? WHERE coupon_id=? AND review_user=?",
                number, couponId, claim.get("review_user"));
        return new Discount(new BigDecimal(claim.get("discount").toString()).movePointLeft(2));
    }
}
