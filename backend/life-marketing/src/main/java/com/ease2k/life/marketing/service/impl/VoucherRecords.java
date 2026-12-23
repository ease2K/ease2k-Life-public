package com.ease2k.life.marketing.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.life.marketing.entity.SeckillVoucher;
import com.ease2k.life.marketing.entity.Voucher;
import com.ease2k.life.marketing.mapper.VoucherMapper;
import com.ease2k.life.marketing.service.SeckillVoucherService;
import com.ease2k.life.user.utils.UserHolder;
import com.ease2k.life.marketing.exception.VoucherException;
import com.ease2k.life.marketing.constant.VoucherMessageConstant;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.util.List;

/**
 * 管理到店券和秒杀活动，点评适配器负责封装响应。
 */
public abstract class VoucherRecords extends ServiceImpl<VoucherMapper, Voucher> {

    // 秒杀库存和活动时段维护服务。
    @Resource
    private SeckillVoucherService seckillVoucherService;

    /**
     * 查询商铺已上架的优惠券
     * @param shopId 商铺 ID
     * @return 优惠券列表
     */
    protected List<Voucher> listedVouchers(Long shopId) {
        // 匿名访客只看活动，登录后同时返回本人的已购标记。
        var user = UserHolder.getUser();
        return getBaseMapper().queryVoucherOfShop(shopId, user == null ? null : user.getId());
    }

    /**
     * 新增秒杀优惠券
     * @param voucher 包含库存和秒杀时段的优惠券信息
     * @throws VoucherException 库存非正、时间缺失或按秒计算的活动时段无效
     */
    @Transactional("reviewTransactionManager")
    public void addSeckillVoucher(Voucher voucher) {
        // 数据库活动时间精确到秒，避免截断后产生空时段。
        if (voucher.getStock() == null || voucher.getStock() <= 0 || voucher.getBeginTime() == null
                || voucher.getEndTime() == null || !voucher.getEndTime().withNano(0).isAfter(voucher.getBeginTime())) {
            throw new VoucherException(VoucherMessageConstant.BAD_ACTIVITY);
        }
        voucher.setType(1).setBeginTime(voucher.getBeginTime().withNano(0)).setEndTime(voucher.getEndTime().withNano(0));
        save(voucher);
        // 用保存后回填的优惠券 ID 关联库存和秒杀时段。
        SeckillVoucher seckillVoucher = new SeckillVoucher();
        seckillVoucher.setVoucherId(voucher.getId());
        seckillVoucher.setStock(voucher.getStock());
        seckillVoucher.setBeginTime(voucher.getBeginTime());
        seckillVoucher.setEndTime(voucher.getEndTime());
        seckillVoucherService.save(seckillVoucher);
    }
}
