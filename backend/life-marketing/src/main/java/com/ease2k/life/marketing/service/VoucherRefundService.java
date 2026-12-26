package com.ease2k.life.marketing.service;

import com.ease2k.life.marketing.entity.VoucherTransition;
import com.ease2k.life.marketing.exception.VoucherRefundException;
import com.ease2k.life.marketing.mapper.VoucherOrderMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.ease2k.life.marketing.constant.VoucherRefundMessageConstant.INVALID;

/**
 * 退款申请和完成使用两个短事务，任务中断后从退款中继续处理。
 */
@Service
@RequiredArgsConstructor
public class VoucherRefundService {
    private final VoucherOrderMapper orders;

    /**
     * 与核销竞争同一笔待使用订单。
     * @param id 订单号
     * @param user 本人编号，过期任务为空
     * @throws VoucherRefundException 订单不可退款
     */
    @Transactional("reviewTransactionManager")
    public void request(long id, Long user) {
        String reason = user == null ? "过期退款" : "主动退款";
        if (orders.startRefund(id, user, reason) == 0) {
            if (user == null) return;
            Integer state = orders.tradeState(id, user);
            if (state != null && (state == 5 || state == 6)) return;
            throw new VoucherRefundException(INVALID);
        }
        if (orders.audit(id, VoucherTransition.REFUND, user == null ? "SYSTEM" : "USER", user, reason) != 1) {
            throw new VoucherRefundException(INVALID);
        }
    }

    /**
     * 模拟全额退回，同一订单只释放一次库存。
     * @param id 订单号
     * @throws VoucherRefundException 退款流水写入失败
     */
    @Transactional("reviewTransactionManager")
    public void complete(long id) {
        if (orders.finishRefund(id) == 0) return;
        if (orders.audit(id, VoucherTransition.RETURNED, "SYSTEM", null, "模拟全额退款") != 1) {
            throw new VoucherRefundException(INVALID);
        }
        if (orders.releaseStock(id) == 1) orders.enqueueRelease(id);
    }
}
