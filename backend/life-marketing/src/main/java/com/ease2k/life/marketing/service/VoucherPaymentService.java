package com.ease2k.life.marketing.service;

import com.ease2k.life.marketing.entity.VoucherTransition;
import com.ease2k.life.marketing.exception.VoucherPaymentException;
import com.ease2k.life.marketing.exception.VoucherException;
import com.ease2k.life.marketing.mapper.VoucherOrderMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static com.ease2k.life.marketing.constant.VoucherPaymentMessageConstant.INVALID;
import static com.ease2k.life.marketing.constant.VoucherMessageConstant.NOT_FOUND;

/**
 * 模拟支付与关闭订单共用状态条件，流水失败时整体回滚。
 */
@Service
@RequiredArgsConstructor
public class VoucherPaymentService {
    private final VoucherOrderMapper orders;
    private final ObjectProvider<VoucherStore> stores;

    /**
     * 只返回本人快照。
     * @param id 订单号
     * @param user 顾客编号
     * @return 订单详情
     * @throws VoucherException 订单不属于本人
     */
    public Map<String, Object> detail(long id, long user) {
        var row = orders.detail(id, user, null);
        if (row == null) throw new VoucherException(NOT_FOUND);
        return row;
    }

    /**
     * 支付前再次校验门店，重复支付不延长使用期限。
     * @param id 订单编号
     * @param user 顾客编号
     * @throws VoucherPaymentException 订单不可支付
     */
    @Transactional("reviewTransactionManager")
    public void pay(long id, long user) {
        Long shop = orders.paidShop(id, user);
        if (shop == null || !stores.getIfAvailable(() -> VoucherStore.DISABLED).enabled(shop)) throw new VoucherPaymentException(INVALID);
        if (orders.payment(id, user) == 0) {
            if (Integer.valueOf(2).equals(orders.tradeState(id, user))) return;
            throw new VoucherPaymentException(INVALID);
        }
        if (orders.audit(id, VoucherTransition.PAY, "USER", user, "模拟支付") != 1) throw new VoucherPaymentException(INVALID);
    }

    /**
     * 只有首次成功关闭才释放库存，任务重跑可直接返回。
     * @param id 订单编号
     * @param user 顾客编号，超时任务传空
     * @throws VoucherPaymentException 订单不可取消
     */
    @Transactional("reviewTransactionManager")
    public void cancel(long id, Long user) {
        String reason = user == null ? "支付超时" : "主动取消";
        if (orders.cancelTrade(id, user, reason) == 0) {
            if (user == null || Integer.valueOf(4).equals(orders.tradeState(id, user))) return;
            throw new VoucherPaymentException(INVALID);
        }
        if (orders.audit(id, VoucherTransition.CANCEL, user == null ? "SYSTEM" : "USER", user, reason) != 1) {
            throw new VoucherPaymentException(INVALID);
        }
        if (orders.releaseStock(id) == 1) orders.enqueueRelease(id);
    }
}
