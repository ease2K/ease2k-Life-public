package com.ease2k.life.marketing.service.impl;

import com.ease2k.life.marketing.mapper.VoucherOrderMapper;
import com.ease2k.life.marketing.service.*;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.util.List;
import java.util.Map;
import static org.mockito.Mockito.*;

/**
 * 验证消费锁失效与定时任务逐单隔离。
 */
class VoucherWorkerTest {
    private final VoucherOrderMapper orders = mock();

    /**
     * 同号重投完成确认后锁已失效，不再释放。
     */
    @Test
    void lostLock() {
        var locks = mock(RedissonClient.class);
        var lock = mock(RLock.class);
        when(locks.getLock(anyString())).thenReturn(lock);
        when(lock.tryLock()).thenReturn(true);
        when(orders.findOrderId(1L, 2L)).thenReturn(3L);
        var queue = mock(SeckillQueue.class);
        var consumer = new SeckillConsumer(mock(StringRedisTemplate.class), null, orders, queue, locks);
        var message = MapRecord.create("orders", Map.of("user", "1", "voucher", "2", "id", "3", "time", "1"));
        consumer.consume(message);
        verify(queue).finish(1L, 2L, "3", "SUCCESS", message.getId().getValue());
        verify(lock).isHeldByCurrentThread();
        verify(lock, never()).unlock();
    }

    /**
     * 四种任务的首条均失败，第二条仍正常执行。
     */
    @Test
    void continuesBatch() {
        var payments = mock(VoucherPaymentService.class);
        var refunds = mock(VoucherRefundService.class);
        var stock = mock(VoucherStockCompensationService.class);
        var jobs = new VoucherTradeJobs(orders, payments, refunds, stock);
        var batch = List.of(1L, 2L);
        when(orders.overdue()).thenReturn(batch);
        when(orders.refundBatch(anyBoolean())).thenReturn(batch);
        when(orders.pendingReleases()).thenReturn(batch);
        doThrow(IllegalStateException.class).when(payments).cancel(1L, null);
        doThrow(IllegalStateException.class).when(refunds).request(1L, null);
        doThrow(IllegalStateException.class).when(refunds).complete(1L);
        doThrow(IllegalStateException.class).when(stock).deliver(1L);
        jobs.closeUnpaid();
        jobs.expire();
        jobs.resume();
        jobs.compensate();
        verify(payments).cancel(2L, null);
        verify(refunds).request(2L, null);
        verify(refunds).complete(2L);
        verify(stock).deliver(2L);
    }
}
