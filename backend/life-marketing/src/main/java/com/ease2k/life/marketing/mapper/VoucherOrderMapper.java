package com.ease2k.life.marketing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.life.marketing.entity.VoucherOrder;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 优惠券订单数据访问接口
 */
public interface VoucherOrderMapper extends BaseMapper<VoucherOrder> {
    /**
     * 按一人一券唯一索引查询已提交的订单号
     * @param user 用户 ID
     * @param voucher 优惠券 ID
     * @return 已购订单号，未购买时返回 null
     */
    @Select("SELECT id FROM tb_voucher_order WHERE user_id = #{user} AND voucher_id = #{voucher}")
    Long findOrderId(@Param("user") Long user, @Param("voucher") Long voucher);

    /**
     * 扣减失败后查询库存，区分售罄与活动无效
     * @param id 优惠券 ID
     * @return 剩余库存，活动不存在时返回 null
     */
    @Select("SELECT stock FROM tb_seckill_voucher WHERE voucher_id = #{id}")
    Integer findStock(Long id);

    /**
     * 按请求受理时间核对活动时段，仅在券已上架且库存充足时扣减一张
     * @param id 优惠券 ID
     * @param time Redis 受理请求时的北京时间
     * @return 更新行数，1 表示扣减成功，0 表示不满足扣减条件
     */
    int deduct(@Param("id") Long id, @Param("time") java.time.LocalDateTime time);

    /**
     * 按订单号倒序查询个人中心的订单摘要
     * @param user 用户 ID
     * @param offset 跳过的订单条数，从 0 开始
     * @return 最多 10 条订单摘要，订单号按字符串返回
     */
    List<Map<String, Object>> mine(@Param("user") Long user, @Param("offset") long offset);
}
