package com.ease2k.life.marketing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.life.marketing.entity.Voucher;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 优惠券数据访问接口
 */
public interface VoucherMapper extends BaseMapper<Voucher> {

    /**
     * 查询商铺已上架的优惠券
     * @param shopId 商铺 ID
     * @param userId 当前用户，未登录时为空
     * @return 优惠券列表
     */
    List<Voucher> queryVoucherOfShop(@Param("shopId") Long shopId, @Param("userId") Long userId);
}
