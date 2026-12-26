package com.ease2k.life.marketing.service;

import com.ease2k.life.marketing.mapper.VoucherOrderMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每单独立提交，重复扫描由状态条件防重。
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "review.trade.jobs", matchIfMissing = true)
public class VoucherTradeJobs {
    private final VoucherOrderMapper orders;
    private final VoucherPaymentService payments;
    private final VoucherRefundService refunds;
    private final VoucherStockCompensationService stock;

    /**
     * 支付截止时刻起允许自动关闭。
     */
    @Scheduled(fixedDelay = 30000)
    public void closeUnpaid() {
        orders.overdue().forEach(id -> payments.cancel(id, null));
    }

    /**
     * 到期券不能核销，自动发起全额退款。
     */
    @Scheduled(fixedDelay = 300000)
    public void expire() {
        orders.refundBatch(false).forEach(id -> refunds.request(id, null));
    }

    /**
     * 重启后继续完成已领取的模拟退款。
     */
    @Scheduled(fixedDelay = 30000)
    public void resume() {
        orders.refundBatch(true).forEach(refunds::complete);
    }

    /**
     * 每个补偿事件独立认领和提交。
     */
    @Scheduled(fixedDelay = 5000)
    public void compensate() {
        orders.pendingReleases().forEach(stock::deliver);
    }
}
