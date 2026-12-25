package com.ease2k.life.takeout.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 外卖员工记录，权限以数据库中的当前值为准。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Employee implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long id;

    private String username;

    private String name;

    private String password;

    private String phone;

    private String sex;

    private String idNumber;

    private Integer status;

    // 权限位掩码仅供服务端鉴权使用，不随员工信息接口返回。
    @JsonIgnore
    private Integer permissionMask;

    // Life 的登录版本只用于校验令牌，不对外展示。
    @JsonIgnore
    private String sessionVersion;

    // 初始密码和重置密码仅能用于进入改密流程。
    private boolean mustChange;
    private LocalDateTime lastLogin;
    private String lastIp;

    // 员工目录使用服务端计算的角色与业务权限，不向客户端暴露位掩码。
    private String role;
    private java.util.List<String> permissions;

    //@JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createTime;

    //@JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updateTime;

    private Long createUser;

    private Long updateUser;

}
