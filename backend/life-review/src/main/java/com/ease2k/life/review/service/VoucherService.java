package com.ease2k.life.review.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.marketing.entity.Voucher;

/**
 * 优惠券服务接口
 */
public interface VoucherService extends IService<Voucher> {

    /**
     * 查询商铺已上架的优惠券
     * @param shopId 商铺 ID
     * @return 优惠券列表
     */
    Result queryVoucherOfShop(Long shopId);

    /**
     * 新增秒杀优惠券
     * @param voucher 包含库存和秒杀时段的优惠券信息
     */
    void addSeckillVoucher(Voucher voucher);
}
