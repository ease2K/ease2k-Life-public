package com.ease2k.life.server;

import com.ease2k.life.merchant.MerchantLogin;

import com.ease2k.life.takeout.dto.EmployeeDTO;
import com.ease2k.life.takeout.dto.EmployeeLoginDTO;
import com.ease2k.life.takeout.dto.PasswordEditDTO;
import com.ease2k.life.takeout.entity.Employee;
import com.ease2k.life.takeout.exception.PasswordErrorException;
import com.ease2k.life.merchant.constant.MerchantAccountMessageConstant;
import com.ease2k.life.merchant.exception.MerchantAccountException;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 只在 Life 装配登录保护。账号行锁串行化同一账号的尝试，避免并发绕过失败次数。
 */
@Aspect
@Component
public class AccountLogin {
    private final MerchantLogin loginGuard;
    private final TransactionTemplate transactions;
    private final HttpServletRequest request;

    /**
     * 登录状态与员工记录均在外卖库中维护。
     * @param loginGuard 商户登录保护
     * @param manager 外卖事务管理器
     * @param request 当前登录请求
     */
    public AccountLogin(MerchantLogin loginGuard, @Qualifier("transactionManager") PlatformTransactionManager manager,
                        HttpServletRequest request) {
        this.loginGuard = loginGuard;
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
    @Around("execution(* com.ease2k.life.takeout.service.impl.EmployeeServiceImpl.login(..)) && args(form)")
    public Employee login(ProceedingJoinPoint call, EmployeeLoginDTO form) {
        Object result = transactions.execute(tx -> {
            Long id = loginGuard.lock(form.getUsername());
            if (id == null) return verify(call);
            Employee employee;
            try {
                employee = verify(call);
            } catch (PasswordErrorException failure) {
                loginGuard.failed(id);
                return failure;
            }
            employee.setSessionVersion(loginGuard.succeeded(id, request.getRemoteAddr()));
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
     * 新增或改名时保留统一商家内部岗位的命名空间，避免员工抢占其他店铺的标识。
     * @param form 员工资料
     * @throws MerchantAccountException 使用保留前缀
     */
    @Before("(execution(* com.ease2k.life.takeout.service.impl.EmployeeServiceImpl.save(..)) || "
            + "execution(* com.ease2k.life.takeout.service.impl.EmployeeServiceImpl.update(..))) && args(form)")
    public void checkEmployeeName(EmployeeDTO form) {
        String username = form.getUsername();
        if (username != null && java.text.Normalizer.normalize(username, java.text.Normalizer.Form.NFKC)
                .strip().regionMatches(true, 0, "@life:", 0, 6)) {
            throw new MerchantAccountException(MerchantAccountMessageConstant.RESERVED);
        }
    }

    /**
     * 不能通过重复提交初始密码解除改密限制。
     * @param form 本人改密请求
     * @throws MerchantAccountException 新旧密码相同
     */
    @Before("execution(* com.ease2k.life.takeout.service.impl.EmployeeServiceImpl.editPassword(..)) && args(form)")
    public void differentPassword(PasswordEditDTO form) {
        if (form.getOldPassword() != null && form.getOldPassword().equals(form.getNewPassword())) {
            throw new MerchantAccountException(MerchantAccountMessageConstant.REUSED);
        }
    }
}
