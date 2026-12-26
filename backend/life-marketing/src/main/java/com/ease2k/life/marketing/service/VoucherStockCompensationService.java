package com.ease2k.life.marketing.service;

import com.ease2k.life.marketing.mapper.VoucherOrderMapper;
import com.ease2k.life.marketing.service.impl.SeckillQueue;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 只锁定当前事件，Redis 不可用时保留数据库中已经提交的库存和事件。
 */
@Service
@RequiredArgsConstructor
public class VoucherStockCompensationService {
    private final VoucherOrderMapper orders;
    private final SeckillQueue queue;

    /**
     * 失效后即使提交失败，重投也不会多加库存。
     * @param id 事件编号
     */
    @Transactional("reviewTransactionManager")
    public void deliver(long id) {
        Long voucher = orders.claimRelease(id);
        if (voucher == null) return;
        String state;
        try {
            state = queue.release(voucher) ? "DONE" : "WAIT";
        } catch (DataAccessException unavailable) {
            state = "ERROR";
        }
        orders.markRelease(id, state);
    }
}
