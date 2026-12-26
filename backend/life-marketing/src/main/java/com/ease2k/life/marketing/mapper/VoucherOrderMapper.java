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
     * @param state 订单状态，零为全部，负一为取消或退款
     * @param offset 跳过的订单条数，从 0 开始
     * @return 最多 10 条订单摘要，订单号按字符串返回
     */
    List<Map<String, Object>> mine(@Param("user") Long user, @Param("state") int state, @Param("offset") long offset);

    /**
     * 在订单事务中按最新状态写流水，同一动作只能记录一次。
     * @param id 订单编号
     * @param step 状态变化
     * @param role 操作人类型
     * @param actor 操作人编号，系统任务为空
     * @param note 操作说明
     * @return 写入行数
     */
    int audit(@Param("id") long id, @Param("step") com.ease2k.life.marketing.entity.VoucherTransition step,
              @Param("role") String role, @Param("actor") Long actor, @Param("note") String note);

    /**
     * 按当前券面写入快照，秒杀时间使用受理时刻。
     * @param id 订单号
     * @param user 顾客
     * @param voucher 券号
     * @param type 券种
     * @param accepted 受理时间戳（秒），普通券取数据库时间
     * @return 影响行数
     */
    int createTrade(@Param("id") long id, @Param("user") long user, @Param("voucher") long voucher, @Param("type") int type,
                    @Param("accepted") Long accepted);

    /**
     * 只允许本人在截止前支付。
     * @param id 订单编号
     * @param user 本人编号
     * @return 影响行数
     */
    int payment(@Param("id") long id, @Param("user") long user);

    /**
     * 读取本人可支付订单的门店。
     * @param id 订单编号
     * @param user 本人编号
     * @return 查询结果
     */
    Long paidShop(@Param("id") long id, @Param("user") long user);

    /**
     * 读取最新状态，历史单不开放交易。
     * @param id 订单编号
     * @param user 本人编号
     * @return 查询结果
     */
    Integer tradeState(@Param("id") long id, @Param("user") long user);

    /**
     * 系统只能关闭到期单，顾客只能关闭本人订单。
     * @param id 订单编号
     * @param user 顾客编号，系统任务为空
     * @param reason 关闭原因
     * @return 影响行数
     */
    int cancelTrade(@Param("id") long id, @Param("user") Long user, @Param("reason") String reason);

    /**
     * 扫描已过支付期限的订单。
     * @return 查询结果
     */
    List<Long> overdue();

    /**
     * 只有秒杀单需要归还数据库库存。
     * @param id 订单编号
     * @return 影响行数
     */
    int releaseStock(@Param("id") long id);

    /**
     * 在同一事务写入缓存补偿事件。
     * @param id 订单编号
     * @return 影响行数
     */
    int enqueueRelease(@Param("id") long id);

    /**
     * 按用户或门店限定详情范围，平台查询不指定归属。
     * @param id 订单号
     * @param user 本人编号
     * @param shop 门店编号
     * @return 查询结果
     */
    Map<String, Object> detail(@Param("id") long id, @Param("user") Long user, @Param("shop") Long shop);

    /**
     * 领取退款，系统任务只处理已过期的券。
     * @param id 订单号
     * @param user 本人编号或系统空值
     * @param reason 退款原因
     * @return 影响行数
     */
    int startRefund(@Param("id") long id, @Param("user") Long user, @Param("reason") String reason);

    /**
     * 完成模拟退款，拒绝历史退款单。
     * @param id 订单号
     * @return 影响行数
     */
    int finishRefund(@Param("id") long id);

    /**
     * 分批扫描到期单或恢复中断的退款。
     * @param resume 是否恢复
     * @return 查询结果
     */
    List<Long> refundBatch(@Param("resume") boolean resume);

    /**
     * 分批查询可认领事件。
     * @return 查询结果
     */
    List<Long> pendingReleases();

    /**
     * 每个实例跳过其他事务已认领的行。
     * @param id 事件号
     * @return 查询结果
     */
    Long claimRelease(@Param("id") long id);

    /**
     * Redis 异常时退避，预扣未结束时仅延后。
     * @param id 事件号
     * @param state 处理结果
     * @return 影响行数
     */
    int markRelease(@Param("id") long id, @Param("state") String state);

    /**
     * 只匹配当前有效的本人或本店待核销订单。
     * @param id 订单号
     * @param user 顾客编号
     * @param shop 门店编号
     * @return 查询结果
     */
    Map<String, Object> usable(@Param("id") long id, @Param("user") Long user, @Param("shop") Long shop);

    /**
     * 数据库最终裁决核销与退款的竞争。
     * @param id 订单号
     * @param shop 门店编号
     * @param employee 员工编号
     * @return 影响行数
     */
    int verifyTrade(@Param("id") long id, @Param("shop") long shop, @Param("employee") long employee);

    /**
     * 按本店或平台分页，退单包含申请中及已退款。
     * @param shop 门店编号或平台空值
     * @param state 状态，零表示全部，负一表示退款
     * @param offset 偏移量
     * @return 查询结果
     */
    List<Map<String, Object>> tradePage(@Param("shop") Long shop, @Param("state") int state, @Param("offset") long offset);

    /**
     * 按提交顺序展示状态变化及操作人。
     * @param id 订单号
     * @return 查询结果
     */
    List<Map<String, Object>> tradeLogs(@Param("id") long id);

    /**
     * 仅展示未完成事件，不返回内部载荷。
     * @param offset 偏移量
     * @return 查询结果
     */
    List<Map<String, Object>> compensations(@Param("offset") long offset);
}
