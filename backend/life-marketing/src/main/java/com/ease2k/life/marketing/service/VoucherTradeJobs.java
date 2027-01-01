package com.ease2k.life.marketing.service;

import com.ease2k.life.marketing.mapper.VoucherOrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import java.util.List;
import java.util.function.LongConsumer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 每单独立提交，重复扫描由状态条件防重。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "review.trade.jobs", matchIfMissing = true)
public class VoucherTradeJobs {
    private final VoucherOrderMapper orders;
    private final VoucherPaymentService payments;
    private final VoucherRefundService refunds;
    private final VoucherStockCompensationService stock;

    /**
     * 按单隔离异常，失败记录留待下次扫描，日志不输出订单和异常正文。
     * @param task 任务名称
     * @param ids 本批记录
     * @param action 逐单操作
     */
    private void process(String task, List<Long> ids, LongConsumer action) {
        for (Long id : ids) {
            try {
                action.accept(id);
            } catch (RuntimeException failure) {
                log.warn("{}单条处理失败，异常类型 {}", task, failure.getClass().getSimpleName());
            }
        }
    }

    /**
     * 支付截止时刻起允许自动关闭。
     */
    @Scheduled(fixedDelay = 30000)
    public void closeUnpaid() {
        process("关闭未支付订单", orders.overdue(), id -> payments.cancel(id, null));
    }

    /**
     * 到期券不能核销，自动发起全额退款。
     */
    @Scheduled(fixedDelay = 300000)
    public void expire() {
        process("到期退款", orders.refundBatch(false), id -> refunds.request(id, null));
    }

    /**
     * 重启后继续完成已领取的模拟退款。
     */
    @Scheduled(fixedDelay = 30000)
    public void resume() {
        process("继续退款", orders.refundBatch(true), refunds::complete);
    }

    /**
     * 每个补偿事件独立认领和提交。
     */
    @Scheduled(fixedDelay = 5000)
    public void compensate() {
        process("补偿库存", orders.pendingReleases(), stock::deliver);
    }
}
