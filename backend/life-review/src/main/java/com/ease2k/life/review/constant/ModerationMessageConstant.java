package com.ease2k.life.review.constant;

/**
 * 平台内容审核业务提示。
 */
public interface ModerationMessageConstant {
    String INVALID = "请核对内容类型、状态和查询条件";
    String REASON = "请填写 1 至 300 字审核原因";
    String STALE = "内容已删除或状态已变化，请刷新后重试";
}
