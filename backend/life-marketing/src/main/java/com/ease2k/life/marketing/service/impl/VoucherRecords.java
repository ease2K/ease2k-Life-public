package com.ease2k.life.marketing.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.life.marketing.entity.SeckillVoucher;
import com.ease2k.life.marketing.entity.Voucher;
import com.ease2k.life.marketing.mapper.VoucherMapper;
import com.ease2k.life.marketing.service.SeckillVoucherService;
import com.ease2k.life.marketing.exception.ReviewVoucherException;
import com.ease2k.life.marketing.service.VoucherManagement;
import com.ease2k.life.user.utils.UserHolder;
import com.ease2k.life.marketing.exception.VoucherException;
import com.ease2k.life.marketing.constant.VoucherMessageConstant;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static com.ease2k.life.marketing.constant.ReviewVoucherMessageConstant.*;

/**
 * 管理到店券和秒杀活动，点评适配器负责封装响应。
 */
public abstract class VoucherRecords extends ServiceImpl<VoucherMapper, Voucher> implements VoucherManagement {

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

    /**
     * 按券种、商铺和标题检索。
     * @param type 券种
     * @param keyword 关键词
     * @param page 页号
     * @return 当前页和下一页标志
     * @throws ReviewVoucherException 查询条件无效
     */
    @Override
    public Map<String, Object> campaigns(int type, String keyword, int page) {
        if ((type != 0 && type != 1) || page < 1 || keyword.length() > 128) {
            throw new ReviewVoucherException(INVALID);
        }
        var rows = baseMapper.campaigns(type, keyword.strip(), (page - 1L) * 10);
        return Map.of("items", rows.stream().limit(10).toList(), "hasMore", rows.size() > 10);
    }

    /**
     * 只发布新活动，券面和秒杀库存使用同一点评事务。
     * @param draft 券面和秒杀条件
     * @return 新券编号
     * @throws ReviewVoucherException 商铺不存在或券面、活动条件无效
     */
    @Override
    @Transactional("reviewTransactionManager")
    public long publish(Draft draft) {
        if (draft.type() == null || (draft.type() != 0 && draft.type() != 1)) {
            throw new ReviewVoucherException(INVALID);
        }
        // 金额按分传输，避免超出前端可精确表示的整数范围。
        if (draft.shopId() == null || draft.shopId() <= 0 || draft.title() == null || draft.title().isBlank()
                || draft.title().length() > 255 || (draft.subTitle() != null && draft.subTitle().length() > 255)
                || draft.rules() == null || draft.rules().isBlank() || draft.rules().length() > 1024
                || draft.payValue() == null || draft.actualValue() == null || draft.payValue() < 0
                || draft.actualValue() <= 0 || draft.payValue() > draft.actualValue()
                || draft.actualValue() > 9007199254740991L) {
            throw new ReviewVoucherException(TERMS);
        }
        if (baseMapper.shop(draft.shopId()) == null) throw new ReviewVoucherException(SHOP);
        int days = draft.validDays() == null ? 30 : draft.validDays();
        if (days < 1 || days > 3650) throw new ReviewVoucherException(TERMS);
        var voucher = new Voucher().setValidDays(days).setShopId(draft.shopId()).setTitle(draft.title().strip())
                .setSubTitle(draft.subTitle() == null ? "" : draft.subTitle().strip()).setRules(draft.rules().strip())
                .setPayValue(draft.payValue()).setActualValue(draft.actualValue()).setType(draft.type()).setStatus(1);
        if (draft.type() == 1) {
            // 沿用队列的北京时间，时段须落在 MySQL TIMESTAMP 可存储范围内。
            if (draft.stock() == null || draft.stock() <= 0 || draft.beginTime() == null || draft.endTime() == null
                    || !draft.endTime().withNano(0).isAfter(draft.beginTime())
                    || !draft.endTime().withNano(0).isAfter(LocalDateTime.now(SeckillQueue.ZONE))
                    || draft.beginTime().getYear() < 1971 || draft.endTime().getYear() > 2037) {
                throw new ReviewVoucherException(SALE);
            }
            addSeckillVoucher(voucher.setStock(draft.stock()).setBeginTime(draft.beginTime()).setEndTime(draft.endTime()));
        } else {
            if (draft.stock() != null || draft.beginTime() != null || draft.endTime() != null) {
                throw new ReviewVoucherException(INVALID);
            }
            save(voucher);
        }
        return voucher.getId();
    }

    /**
     * 不对已进入预扣流程的秒杀券直接改状态。
     * @param id 券编号
     * @param listed 是否上架
     * @throws ReviewVoucherException 状态或券种不符
     */
    @Override
    public void visibility(long id, boolean listed) {
        if (baseMapper.visibility(id, listed ? 2 : 1, listed ? 1 : 2) != 1) {
            throw new ReviewVoucherException(STALE);
        }
    }

    /**
     * 分页查看已落库订单。
     * @param id 券编号
     * @param page 页号
     * @return 订单明细和翻页标记
     * @throws ReviewVoucherException 编号或页码无效
     */
    @Override
    public Map<String, Object> records(long id, int page) {
        if (id <= 0 || page < 1) throw new ReviewVoucherException(INVALID);
        var rows = baseMapper.records(id, (page - 1L) * 10);
        return Map.of("items", rows.stream().limit(10).toList(), "hasMore", rows.size() > 10);
    }
}
