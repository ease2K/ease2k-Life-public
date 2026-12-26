package com.ease2k.life.takeout.authorization;

import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.entity.Employee;
import com.ease2k.life.takeout.exception.BaseException;

import java.util.Arrays;
import java.util.List;

/**
 * 平台与门店权限互斥，角色位始终不可分配，旧整组权限继续兼容。
 */
public enum AdminPermission {
    PLATFORM_SHOPS(0),
    // 平台统计独立授权，不可分配给门店。
    PLATFORM_ANALYTICS(0),
    AUDIT(0),
    ACCOUNT(0),
    ADMIN(0),
    DASHBOARD(1),
    ORDERS(2),
    CATALOG(4),
    REPORTS(8),
    SHOP_STATUS(16),
    // 跳过平台和店长标识，查询、处理、取消以及菜单和库存写入彼此独立。
    ORDER_VIEW(128), ORDER_PROCESS(256), ORDER_CANCEL(512),
    CATALOG_VIEW(1024), CATALOG_EDIT(2048), STOCK_EDIT(4096),
    // 到店券独立授权，旧外卖订单权限不能核销。
    VOUCHER_VERIFY(8192);

    // 平台账号仅持有专用角色位。店长保留旧标识，授权时包含全部业务能力。
    public static final int PLATFORM_MASK = 32;
    public static final int OWNER_MASK = 64 | 31;

    private static final String ADMIN_USERNAME = "admin";
    private final int bit;

    /**
     * 角色专用权限使用零位，员工授权接口拒绝这类权限。
     * @param bit 可分配的业务权限位
     */
    AdminPermission(int bit) {
        this.bit = bit;
    }

    /**
     * 判断账号名是否为内置管理员。
     */
    public static boolean isAdministrator(String username) {
        return ADMIN_USERNAME.equalsIgnoreCase(username);
    }

    /**
     * 读取服务端持久化角色，不信任客户端或令牌中缓存的权限。
     * @param employee 已认证员工
     * @return 是否为平台管理员
     */
    public static boolean platform(Employee employee) {
        return employee != null && Integer.valueOf(PLATFORM_MASK).equals(employee.getPermissionMask());
    }

    /**
     * 保留旧版内置店长，普通员工即使拥有全部业务权限也不升级为店长。
     * @param employee 员工身份
     * @return 是否为店长
     */
    public static boolean owner(Employee employee) {
        return employee != null && !platform(employee) && (isAdministrator(employee.getUsername())
                || Integer.valueOf(OWNER_MASK).equals(employee.getPermissionMask()));
    }

    /**
     * 账号操作共用，平台接口和本店业务分别授权。
     * @param employee 服务端当前员工
     * @return 是否允许执行
     */
    public boolean allows(Employee employee) {
        if (employee == null) {
            return false;
        }
        if (this == AUDIT) return platform(employee) || owner(employee);
        if (this == ACCOUNT) return true;
        if (this == PLATFORM_SHOPS || this == PLATFORM_ANALYTICS) return platform(employee);
        if (platform(employee)) return false;
        if (owner(employee)) return true;
        int mask = employee.getPermissionMask() == null ? 0 : employee.getPermissionMask();
        // 写权限隐含所属模块的读取权限，旧的 ORDERS 和 CATALOG 仍代表整组。
        int accepted = switch (this) {
            case ORDER_VIEW -> bit | ORDERS.bit | ORDER_PROCESS.bit | ORDER_CANCEL.bit;
            case ORDER_PROCESS, ORDER_CANCEL -> bit | ORDERS.bit;
            case CATALOG_VIEW -> bit | CATALOG.bit | CATALOG_EDIT.bit | STOCK_EDIT.bit;
            case CATALOG_EDIT, STOCK_EDIT -> bit | CATALOG.bit;
            default -> bit;
        };
        return (mask & accepted) != 0;
    }

    /**
     * 兼容旧整组授权，避免重复返回整组及其子权限。
     * @param employee 当前员工
     * @return 可回显的业务权限
     */
    public static List<String> businessPermissionsOf(Employee employee) {
        return Arrays.stream(values())
                // 对旧客户端仍返回原整组代码；细分授权返回具体能力，避免回显时扩大权限。
                .filter(permission -> permission.bit != 0 && permission.allows(employee))
                .filter(permission -> switch (permission) {
                    case ORDER_VIEW, ORDER_PROCESS, ORDER_CANCEL -> !ORDERS.allows(employee);
                    case CATALOG_VIEW, CATALOG_EDIT, STOCK_EDIT -> !CATALOG.allows(employee);
                    default -> true;
                })
                .map(Enum::name)
                .toList();
    }

    /**
     * 将权限代码转换为掩码，空列表表示清空权限。
     */
    public static int maskOf(List<String> permissions) {
        // 空列表表示清空权限，缺少列表时需要提示调用方重新提交。
        if (permissions == null) {
            throw new BaseException(MessageConstant.EMPLOYEE_PERMISSIONS_REQUIRED);
        }
        int mask = 0;
        for (String code : permissions) {
            AdminPermission permission;
            try {
                permission = code == null ? null : valueOf(code);
            } catch (IllegalArgumentException ex) {
                throw new BaseException(MessageConstant.EMPLOYEE_PERMISSION_INVALID);
            }
            if (permission == null || permission.bit == 0) {
                throw new BaseException(MessageConstant.EMPLOYEE_PERMISSION_INVALID);
            }
            mask |= permission.bit;
        }
        return mask;
    }
}
