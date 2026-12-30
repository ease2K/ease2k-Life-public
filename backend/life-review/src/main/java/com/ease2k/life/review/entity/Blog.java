package com.ease2k.life.review.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 探店笔记
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("tb_blog")
public class Blog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 主键
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    // 商铺 ID
    private Long shopId;
    // 发布者 ID
    private Long userId;
    // 发布者头像
    @TableField(exist = false)
    private String icon;
    // 发布者昵称
    @TableField(exist = false)
    private String name;
    // 当前用户是否已点赞
    @TableField(exist = false)
    private Boolean isLike;

    // 0 公开，1 平台隐藏，2 待审，3 驳回。提交接口忽略客户端状态。
    private Integer hidden;

    // 标题
    private String title;

    // 探店图片，最多 9 张，路径用逗号分隔
    private String images;

    // 笔记正文
    private String content;

    // 点赞数量
    private Integer liked;

    // 评论数量
    private Integer comments;

    // 创建时间
    private LocalDateTime createTime;

    // 更新时间
    private LocalDateTime updateTime;


}
