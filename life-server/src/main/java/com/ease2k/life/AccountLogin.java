package com.ease2k.life;

import com.ease2k.dto.EmployeeLoginDTO;
import com.ease2k.dto.PasswordEditDTO;
import com.ease2k.entity.Employee;
import com.ease2k.exception.PasswordErrorException;
import com.ease2k.life.constant.MerchantAccountMessageConstant;
import com.ease2k.life.exception.MerchantAccountException;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 只在 Life 装配登录保护。账号行锁串行化同一账号的尝试，避免并发绕过失败次数。
 */
@Aspect
@Component
public class AccountLogin {
    private final JdbcTemplate db;
    private final TransactionTemplate transactions;
    private final HttpServletRequest request;

    /**
     * 登录状态与员工记录均在外卖库中维护。
     * @param db 外卖库
     * @param manager 外卖事务管理器
     * @param request 当前登录请求
     */
    public AccountLogin(JdbcTemplate db, @Qualifier("transactionManager") PlatformTransactionManager manager,
                        HttpServletRequest request) {
        this.db = db;
        this.transactions = new TransactionTemplate(manager);
        this.request = request;
    }

    /**
     * 先提交错误次数，再返回业务异常。其他数据库异常仍回滚整个登录事务。
     * @param call 原有密码验证流程
     * @param form 登录凭据
     * @return 已写入当前会话版本的员工
     * @throws MerchantAccountException 账号临时锁定
     * @throws PasswordErrorException 密码不匹配
     */
    @Around("execution(* com.ease2k.service.impl.EmployeeServiceImpl.login(..)) && args(form)")
    public Employee login(ProceedingJoinPoint call, EmployeeLoginDTO form) {
        Object result = transactions.execute(tx -> {
            var ids = db.queryForList("SELECT id FROM life_employee WHERE username=? FOR UPDATE",
                    Long.class, form.getUsername());
            if (ids.isEmpty()) return verify(call);
            long id = ids.getFirst();
            Boolean locked = db.queryForObject("SELECT COALESCE(locked_until>NOW(),0) FROM life_account_security "
                    + "WHERE employee_id=? FOR UPDATE", Boolean.class, id);
            if (Boolean.TRUE.equals(locked)) throw new MerchantAccountException(MerchantAccountMessageConstant.LOCKED);
            Employee employee;
            try {
                employee = verify(call);
            } catch (PasswordErrorException failure) {
                // MySQL 单表赋值按从左到右执行。固定窗口结束后从第一次失败重新计数。
                db.update("UPDATE life_account_security SET failures=IF(window_start IS NULL OR "
                        + "window_start<=NOW()-INTERVAL 15 MINUTE,1,failures+1),"
                        + "window_start=IF(failures=1,NOW(),window_start),"
                        + "locked_until=IF(failures>=5,NOW()+INTERVAL 15 MINUTE,NULL) WHERE employee_id=?", id);
                return failure;
            }
            // 只使用连接来源，不直接采信客户端提交的转发头。
            db.update("UPDATE life_account_security SET failures=0,window_start=NULL,locked_until=NULL,"
                    + "last_login=NOW(),last_ip=? WHERE employee_id=?", request.getRemoteAddr(), id);
            employee.setSessionVersion(db.queryForObject("SELECT CONCAT('life:',revision) FROM life_account_security "
                    + "WHERE employee_id=?", String.class, id));
            return employee;
        });
        if (result instanceof PasswordErrorException failure) throw failure;
        return (Employee) result;
    }

    /**
     * 保留原有账号校验和旧密码升级逻辑。
     * @param call 登录调用
     * @return 通过校验的员工
     * @throws IllegalStateException 底层出现未声明的受检异常
     */
    private Employee verify(ProceedingJoinPoint call) {
        try {
            return (Employee) call.proceed();
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }

    /**
     * 不能通过重复提交初始密码解除改密限制。
     * @param form 本人改密请求
     * @throws MerchantAccountException 新旧密码相同
     */
    @Before("execution(* com.ease2k.service.impl.EmployeeServiceImpl.editPassword(..)) && args(form)")
    public void differentPassword(PasswordEditDTO form) {
        if (form.getOldPassword() != null && form.getOldPassword().equals(form.getNewPassword())) {
            throw new MerchantAccountException(MerchantAccountMessageConstant.REUSED);
        }
    }
}
