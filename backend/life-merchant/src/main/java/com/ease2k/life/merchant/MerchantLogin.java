package com.ease2k.life.merchant;

import java.util.Objects;
import com.ease2k.life.merchant.constant.MerchantAccountMessageConstant;
import com.ease2k.life.merchant.exception.MerchantAccountException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 登录锁、失败计数及会话版本必须与原员工校验共享一个外卖事务。
 */
@Service
@RequiredArgsConstructor
@Transactional(transactionManager = "transactionManager", propagation = Propagation.MANDATORY)
public class MerchantLogin {
    private final JdbcTemplate db;
    private final MerchantOperations operations;

    /**
     * 按固定顺序锁定账号和安全记录，未知账号交回原登录逻辑处理。
     * @param username 登录名
     * @return 员工编号，账号不存在时为空
     * @throws MerchantAccountException 账号暂时锁定或不允许使用密码登录
     */
    public Long lock(String username) {
        // 按库中实际账号拒绝内部岗位，避免额外查询，也不接受客户端改变大小写或尾部空白。
        var ids = db.queryForList("""
                SELECT IF(username LIKE '@life:%' AND permission_mask=?,0,id)
                FROM life_employee WHERE username=? FOR UPDATE
                """, Long.class, operations.ownerMask(), username);
        if (ids.isEmpty()) return null;
        long id = Objects.requireNonNull(ids.getFirst());
        if (id == 0) throw new MerchantAccountException(MerchantAccountMessageConstant.CHANGED);
        Boolean locked = db.queryForObject("SELECT COALESCE(locked_until>NOW(),0) FROM life_account_security "
                + "WHERE employee_id=? FOR UPDATE", Boolean.class, id);
        if (Boolean.TRUE.equals(locked)) throw new MerchantAccountException(MerchantAccountMessageConstant.LOCKED);
        return id;
    }

    /**
     * 仅密码不匹配时计数，调用方提交后再报告失败。
     * @param id 已锁定的员工编号
     */
    public void failed(long id) {
        // MySQL 单表赋值按从左到右执行。固定窗口结束后从第一次失败重新计数。
        db.update("UPDATE life_account_security SET failures=IF(window_start IS NULL OR "
                + "window_start<=NOW()-INTERVAL 15 MINUTE,1,failures+1),"
                + "window_start=IF(failures=1,NOW(),window_start),"
                + "locked_until=IF(failures>=5,NOW()+INTERVAL 15 MINUTE,NULL) WHERE employee_id=?", id);
    }

    /**
     * 清除失败窗口并读取最新会话版本。
     * @param id 已锁定的员工编号
     * @param ip 当前连接来源
     * @return 员工会话版本
     */
    public String succeeded(long id, String ip) {
        // 只使用连接来源，不直接采信客户端提交的转发头。
        db.update("UPDATE life_account_security SET failures=0,window_start=NULL,locked_until=NULL,"
                + "last_login=NOW(),last_ip=? WHERE employee_id=?", ip, id);
        return db.queryForObject("SELECT CONCAT('life:',revision) FROM life_account_security "
                + "WHERE employee_id=?", String.class, id);
    }
}
