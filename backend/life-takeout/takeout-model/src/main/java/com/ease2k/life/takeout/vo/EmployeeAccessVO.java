package com.ease2k.life.takeout.vo;

import java.util.List;

/**
 * 管理端根据服务端角色展示独立工作区。
 * @param admin 是否有本店员工管理权限
 * @param permissions 可用的门店业务权限
 * @param role 平台管理员、店长或员工
 * @param mustChange 是否仅允许改密或退出
 */
public record EmployeeAccessVO(boolean admin, List<String> permissions, String role, boolean mustChange) {
}
