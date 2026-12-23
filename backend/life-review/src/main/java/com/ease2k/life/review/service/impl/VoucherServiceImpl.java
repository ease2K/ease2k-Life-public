package com.ease2k.life.review.service.impl;

import com.ease2k.life.marketing.service.impl.VoucherRecords;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.service.VoucherService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * 将营销中心的业务结果适配为原有点评接口响应。
 */
@Service
@Qualifier("reviewTransactionManager")
public class VoucherServiceImpl extends VoucherRecords implements VoucherService {
    /**
     * 按点评接口格式返回商铺活动和本人购买标记。
     * @param shopId 商铺编号
     * @return 优惠券列表
     */
    @Override
    public Result queryVoucherOfShop(Long shopId) {
        return Result.ok(listedVouchers(shopId));
    }
}
