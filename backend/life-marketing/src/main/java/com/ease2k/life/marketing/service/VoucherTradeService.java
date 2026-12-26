package com.ease2k.life.marketing.service;

import com.ease2k.life.marketing.entity.VoucherTransition;
import com.ease2k.life.marketing.exception.VoucherException;
import com.ease2k.life.marketing.mapper.VoucherMapper;
import com.ease2k.life.marketing.mapper.VoucherOrderMapper;
import com.ease2k.life.marketing.utils.RedisIdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;


import static com.ease2k.life.marketing.constant.VoucherMessageConstant.*;

/**
 * 下单前检查实时门店资格，下单时重新核对券种和上架状态。
 */
@Service
@RequiredArgsConstructor
public class VoucherTradeService {
    private final ObjectProvider<VoucherStore> stores;
    private final VoucherMapper vouchers;
    private final VoucherOrderMapper orders;
    private final RedisIdWorker ids;

    /**
     * 独立点评缺少门店身份时拒绝新交易。
     * @param voucher 券号
     * @param type 券种
     * @throws VoucherException 券不可售
     */
    public void check(long voucher, int type) {
        var v = vouchers.selectById(voucher);
        if (v == null || v.getType() != type || v.getStatus() != 1 || v.getShopId() == null
                || !stores.getIfAvailable(() -> VoucherStore.DISABLED).enabled(v.getShopId())) {
            throw new VoucherException(UNAVAILABLE);
        }
    }

    /**
     * 普通券与秒杀共用发号器和唯一购买约束。
     * @param user 顾客编号
     * @param voucher 券号
     * @return 字符串订单编号
     * @throws VoucherException 不可售或重复购买
     */
    @Transactional("reviewTransactionManager")
    public String buy(long user, long voucher) {
        check(voucher, 0);
        long id = ids.nextId();
        try {
            if (orders.createTrade(id, user, voucher, 0, null) != 1) throw new VoucherException(UNAVAILABLE);
        } catch (DuplicateKeyException conflict) {
            throw new VoucherException(DUPLICATE);
        }
        if (orders.audit(id, VoucherTransition.CREATE, "USER", user, "普通券下单") != 1) {
            throw new VoucherException(UNAVAILABLE);
        }
        return Long.toString(id);
    }
}
