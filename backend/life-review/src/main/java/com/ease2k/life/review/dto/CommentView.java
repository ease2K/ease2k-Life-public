package com.ease2k.life.review.dto;

import lombok.Data;
import java.time.LocalDateTime;

/**
 * 评论公开信息，已删除的楼主只保留楼层和回复数
 */
@Data
public class CommentView {
    private Long id;
    private Long userId;
    private String name;
    // 所属楼层和直接回复对象分开返回，避免多层递归。
    private Long parentId;
    private Long answerId;
    private String answerName;
    private String content;
    private LocalDateTime createTime;
    private int liked;
    // 以下状态由当前访问者身份和评论可见性决定。
    private Boolean isLike = false;
    private boolean mine;
    private boolean deleted;
    private int replies;
}
