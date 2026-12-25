package com.ease2k.life.user.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 用户详情
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("tb_user_info")
public class UserInfo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 用户 ID
    @TableId(value = "user_id", type = IdType.AUTO)
    private Long userId;

    // 城市名称
    private String city;

    // 个人简介，最多 128 个字符
    private String introduce;

    // 粉丝数量
    private Integer fans;

    // 关注人数
    private Integer followee;

    // 性别，0：男，1：女
    private Boolean gender;

    // 生日
    private LocalDate birthday;

    // 积分
    private Integer credits;

    // 数据库中的会员等级为 0 至 9，0 表示未开通会员
    private Boolean level;

    // 创建时间
    private LocalDateTime createTime;

    // 更新时间
    private LocalDateTime updateTime;


}
