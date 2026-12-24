package com.ease2k.life.marketing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.life.marketing.entity.Voucher;
import org.apache.ibatis.annotations.Param;

import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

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

    /**
     * 在发券事务中核对商铺，避免活动关联不存在的门店。
     * @param id 商铺编号
     * @return 存在时返回商铺编号
     */
    @Select("SELECT id FROM tb_shop WHERE id=#{id} FOR SHARE")
    Long shop(long id);

    /**
     * 分页检索营销活动。
     * @param type 券种
     * @param keyword 标题、商铺名称或编号
     * @param offset 跳过条数
     * @return 包含余量和订单统计的券列表
     */
    List<Map<String, Object>> campaigns(int type, String keyword, long offset);

    /**
     * 按券查询入库订单与核销时间。
     * @param id 券编号
     * @param offset 跳过条数
     * @return 订单明细
     */
    List<Map<String, Object>> records(long id, long offset);

    /**
     * 仅允许普通券在上架和下架间切换，过期或已变更时不更新。
     * @param id 券编号
     * @param previous 预期状态
     * @param next 目标状态
     * @return 变更行数
     */
    @Update("UPDATE tb_voucher SET status=#{next} WHERE id=#{id} AND type=0 AND status=#{previous}")
    int visibility(long id, int previous, int next);
}
