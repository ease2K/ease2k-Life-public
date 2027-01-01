package com.ease2k.life.server.mapper;

import java.util.List;
import org.apache.ibatis.annotations.Param;

/**
 * 平台列表按页获取手动开店门店的最新营业规则。
 */
public interface StoreHoursMapper {
    /**
     * 审计记录与单店设置共用版本和编码。
     * @param shop 门店编号
     * @param version 审计编号
     * @param detail 规则原文
     */
    record Rule(long shop, long version, String detail) {}

    /**
     * 每店最多返回最新的一条，未配置时由调用方应用默认规则。
     * @param ids 非空的门店编号列表
     * @return 对应的营业规则
     */
    List<Rule> latest(@Param("ids") List<Long> ids);
}
