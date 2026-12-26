package com.ease2k.life.server.constant;

/**
 * 统计参数校验提示。
 */
public interface AnalyticsMessageConstant {
    String RANGE = "请选择不超过90天且不晚于今天的日期范围";
    String INVALID = "统计维度或分页参数不正确";
    String UNAVAILABLE = "统计数据暂不可用，请稍后重试";
}
