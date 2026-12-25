package com.ease2k.life.review.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 笔记评论
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("tb_blog_comments")
public class BlogComments implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 主键
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    // 用户 ID
    private Long userId;

    // 笔记 ID
    private Long blogId;

    // 所属一级评论 ID，一级评论自身为 0
    private Long parentId;

    // 被回复的评论 ID
    private Long answerId;

    // 回复的内容
    private String content;

    // 点赞数
    private Integer liked;

    // 评论状态，数据库中 0 表示正常，1 表示被举报，2 表示禁止查看，3 表示作者已删除
    private Integer status;

    // 创建时间
    private LocalDateTime createTime;

    // 更新时间
    private LocalDateTime updateTime;


}
