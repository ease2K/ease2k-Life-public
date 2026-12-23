package com.ease2k.life.review.constant;

/**
 * 笔记评论业务提示
 */
public final class CommentMessageConstant {
    /**
     * 禁止实例化常量类
     */
    private CommentMessageConstant() {}

    public static final String INVALID = "请输入 1 至 255 个字符的评论";
    public static final String MISSING = "评论不存在或已删除";
    public static final String FORBIDDEN = "只能删除自己的评论";
    public static final String PAGE = "评论分页或排序参数无效";
    public static final String FAILED = "评论操作失败，请稍后重试";
}
