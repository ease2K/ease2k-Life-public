package com.ease2k.life.user.dto;

import lombok.Data;

/**
 * 登录用户基本信息
 */
@Data
public class UserDTO {
    // 用户 ID
    private Long id;
    // 用户昵称
    private String nickName;
    // 用户头像
    private String icon;
    // 仅当前用户查询时按部署能力填充，不在公开资料中暴露账户关联。
    private Boolean takeoutOrders;
}
