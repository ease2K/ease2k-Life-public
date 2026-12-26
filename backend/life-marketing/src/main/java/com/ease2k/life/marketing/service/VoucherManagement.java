package com.ease2k.life.marketing.service;

import com.ease2k.life.marketing.exception.ReviewVoucherException;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 点评平台管理到店券，外卖满减券沿用原有管理流程。
 */
public interface VoucherManagement {
    /**
     * 新建到店券，只接收可编辑字段，不接收券号和上架状态。
     * @param shopId 商铺编号
     * @param title 标题
     * @param subTitle 副标题
     * @param rules 使用规则
     * @param payValue 售价，分
     * @param actualValue 面值，分
     * @param type 0 普通券，1 秒杀券
     * @param stock 秒杀库存
     * @param beginTime 开始时间，北京时间
     * @param validDays 使用天数，省略时为 30 天
     * @param endTime 结束时间，北京时间
     */
    record Draft(Long shopId, String title, String subTitle, String rules, Long payValue, Long actualValue,
                 Integer type, Integer stock, LocalDateTime beginTime, Integer validDays, LocalDateTime endTime) {}

    /**
     * 查询普通券或秒杀活动。
     * @param type 券种
     * @param keyword 标题、商铺或编号
     * @param page 页号
     * @return 当前页及下一页标志
     * @throws ReviewVoucherException 查询无效
     */
    Map<String, Object> campaigns(int type, String keyword, int page);

    /**
     * 发布新券。
     * @param draft 券面和活动条件
     * @return 券编号
     * @throws ReviewVoucherException 商铺、券面或活动条件无效
     */
    long publish(Draft draft);

    /**
     * 切换普通券上下架。
     * @param id 券编号
     * @param listed 是否上架
     * @throws ReviewVoucherException 状态或券种不符
     */
    void visibility(long id, boolean listed);

    /**
     * 查询已入库的订单和核销记录。
     * @param id 券编号
     * @param page 页号
     * @return 明细和翻页标记
     * @throws ReviewVoucherException 编号或页码无效
     */
    Map<String, Object> records(long id, int page);
}
