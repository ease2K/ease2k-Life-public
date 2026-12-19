package com.ease2k.review.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.review.dto.Result;
import com.ease2k.review.entity.SeckillVoucher;
import com.ease2k.review.entity.Voucher;
import com.ease2k.review.mapper.VoucherMapper;
import com.ease2k.review.service.ISeckillVoucherService;
import com.ease2k.review.service.IVoucherService;
import com.ease2k.review.utils.UserHolder;
import com.ease2k.review.exception.VoucherException;
import com.ease2k.review.constant.VoucherMessageConstant;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.util.List;

/**
 * 优惠券服务实现
 */
@Service
@Qualifier("reviewTransactionManager")
public class VoucherServiceImpl extends ServiceImpl<VoucherMapper, Voucher> implements IVoucherService {

    // 秒杀库存和活动时段维护服务。
    @Resource
    private ISeckillVoucherService seckillVoucherService;

    /**
     * 查询商铺已上架的优惠券
     * @param shopId 商铺 ID
     * @return 优惠券列表
     */
    @Override
    public Result queryVoucherOfShop(Long shopId) {
        // 匿名访客只看活动，登录后同时返回本人的已购标记。
        var user = UserHolder.getUser();
        List<Voucher> vouchers = getBaseMapper().queryVoucherOfShop(shopId, user == null ? null : user.getId());
        return Result.ok(vouchers);
    }

    /**
     * 新增秒杀优惠券
     * @param voucher 包含库存和秒杀时段的优惠券信息
     * @throws VoucherException 库存非正、时间缺失或按秒计算的活动时段无效
     */
    @Override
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
