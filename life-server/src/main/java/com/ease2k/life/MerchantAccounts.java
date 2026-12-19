package com.ease2k.life;

import com.ease2k.authorization.AdminPermission;
import com.ease2k.authorization.MerchantScope;
import com.ease2k.context.BaseContext;
import com.ease2k.life.constant.MerchantAccountMessageConstant;
import com.ease2k.life.exception.MerchantAccountException;
import com.ease2k.authorization.EmployeePasswords;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 平台只管理指定店铺的店长，店长只能重置本店普通员工的密码。
 */
@Service
@RequiredArgsConstructor
public class MerchantAccounts {
    // 与 AdminPermission.owner 保持一致，兼容原餐厅内置账号。
    private static final String OWNER = "(permission_mask=" + AdminPermission.OWNER_MASK
            + " OR (LOWER(username)='admin' AND permission_mask<>" + AdminPermission.PLATFORM_MASK + "))";
    private static final String STAFF = "(permission_mask & 96)=0 AND LOWER(username)<>'admin'";
    private final JdbcTemplate db;

    /**
     * 平台无需读取个人证件、电话或密码。
     * @param id 账号编号
     * @param username 登录名
     * @param enabled 账号是否启用，与外卖服务开关独立
     * @param lastLogin 最近登录时间
     * @param lastIp 最近登录来源
     * @param mustChange 是否等待首次改密
     */
    public record Owner(long id, String username, boolean enabled, java.time.LocalDateTime lastLogin,
                        String lastIp, boolean mustChange) {}

    /**
     * 按商铺查询店长，停用服务期间仍可维护账号。
     * @param shop 商铺编号
     * @return 店长账号列表
     */
    public List<Owner> owners(long shop) {
        return db.query("SELECT id,username,status,last_login,last_ip,must_change FROM life_employee "
                + "JOIN life_account_security ON employee_id=id WHERE merchant_id=? AND " + OWNER + " ORDER BY id",
                (rs, index) -> new Owner(rs.getLong(1), rs.getString(2), rs.getBoolean(3),
                        rs.getObject(4, java.time.LocalDateTime.class), rs.getString(5), rs.getBoolean(6)), shop);
    }

    /**
     * 状态变更仅作用于目标店长，不修改员工、订单或营业状态。
     * @param shop 商铺编号
     * @param id 店长编号
     * @param enabled 目标状态
     * @throws MerchantAccountException 账号不匹配或状态已变化
     */
    public void change(long shop, long id, Boolean enabled) {
        if (enabled == null || db.update("UPDATE life_employee SET status=?,update_user=?,update_time=NOW() "
                + "WHERE merchant_id=? AND id=? AND status=? AND " + OWNER,
                enabled, BaseContext.getCurrentId(), shop, id, !enabled) != 1) {
            throw new MerchantAccountException(MerchantAccountMessageConstant.CHANGED);
        }
    }

    /**
     * 仅平台入口允许显式指定店铺。
     * @param shop 商铺编号
     * @param id 店长编号
     * @return 一次展示的新密码
     */
    public String resetOwner(long shop, long id) {
        return reset(shop, id, OWNER);
    }

    /**
     * 本店由已认证的店长身份确定。
     * @param id 员工编号
     * @return 一次展示的新密码
     */
    public String resetStaff(long id) {
        return reset(MerchantScope.current(), id, STAFF);
    }

    /**
     * 哈希计算期间不持有行锁，写入时再次核对原密码和角色，避免覆盖并发改密。
     * @param shop 商铺编号
     * @param id 账号编号
     * @param role 服务端固定的目标角色条件
     * @return 仅在更新成功后返回的新密码
     * @throws MerchantAccountException 账号不可管理或密码已变更
     */
    private String reset(long shop, long id, String role) {
        String target = " WHERE merchant_id=? AND id=? AND " + role;
        var old = db.queryForList("SELECT password FROM life_employee" + target, String.class, shop, id);
        if (old.isEmpty()) throw new MerchantAccountException(MerchantAccountMessageConstant.CHANGED);
        String password = EmployeePasswords.generateInitialPassword();
        String hash = EmployeePasswords.hashPassword(password.getBytes(StandardCharsets.UTF_8));
        if (db.update("UPDATE life_employee SET password=?,update_user=?,update_time=NOW()" + target
                + " AND CAST(password AS BINARY)=CAST(? AS BINARY)",
                hash, BaseContext.getCurrentId(), shop, id, old.getFirst()) != 1) {
            throw new MerchantAccountException(MerchantAccountMessageConstant.CHANGED);
        }
        return password;
    }

    /**
     * 平台仅指定店长，本店入口只操作本店普通员工。版本与审计在同一事务内提交。
     * @param shop 平台指定的店铺，本店员工入口传空
     * @param id 目标账号编号
     * @throws MerchantAccountException 目标越权或不存在
     */
    @org.springframework.transaction.annotation.Transactional("transactionManager")
    public void revoke(Long shop, long id) {
        long merchant = shop == null ? MerchantScope.current() : shop;
        String role = shop == null ? STAFF : OWNER;
        if (db.update("UPDATE life_account_security s JOIN life_employee e ON e.id=s.employee_id "
                + "SET s.revision=s.revision+1 WHERE e.merchant_id=? AND e.id=? AND " + role, merchant, id) != 1) {
            throw new MerchantAccountException(MerchantAccountMessageConstant.CHANGED);
        }
        db.update("INSERT INTO life_audit(merchant_id,actor_id,action,target_id) VALUES(?,?,'REVOKE',?)",
                merchant, BaseContext.getCurrentId(), id);
    }
}
