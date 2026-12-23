package com.ease2k.life.server;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.entity.Employee;
import com.ease2k.life.takeout.interceptor.JwtTokenAdminInterceptor;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.method.HandlerMethod;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * 每次借出连接重置 MySQL 会话变量，防止池内连接沿用上一家门店。
 */
public class MerchantDataSource extends HikariDataSource {
    /**
     * 登录前员工查询按唯一账号查找。业务请求和定时任务先绑定门店，再开启事务。
     * @return 当前门店的数据库连接
     * @throws SQLException 初始化失败时关闭连接并拒绝查询
     */
    @Override
    public Connection getConnection() throws SQLException {
        Connection connection = super.getConnection();
        Long shop = MerchantScope.current();
        try (var statement = connection.createStatement()) {
            // 顾客和员工可能拥有相同编号，审计只信任管理拦截器写入的身份。
            Long actor = null;
            boolean stockEdit = false;
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                var request = attributes.getRequest();
                if (request.getAttribute(JwtTokenAdminInterceptor.EMPLOYEE_ACCESS_ATTRIBUTE) instanceof Employee employee) {
                    actor = employee.getId();
                    stockEdit = request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE) instanceof HandlerMethod method
                            && method.getBeanType() == com.ease2k.life.server.controller.admin.MerchantController.class
                            && method.getMethod().getName().equals("update");
                }
            }
            statement.execute("SET @life_shop=" + (shop == null ? 0 : shop) + ", @life_actor=" + actor
                    + ", @life_stock_edit=" + (stockEdit ? 1 : 0));
            return connection;
        } catch (SQLException failure) {
            connection.close();
            throw failure;
        }
    }
}
