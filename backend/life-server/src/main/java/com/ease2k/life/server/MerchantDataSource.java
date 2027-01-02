package com.ease2k.life.server;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.entity.Employee;
import com.ease2k.life.takeout.interceptor.JwtTokenAdminInterceptor;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.method.HandlerMethod;
import com.zaxxer.hikari.HikariDataSource;
import com.mysql.cj.conf.PropertyKey;
import com.mysql.cj.jdbc.ConnectionImpl;
import com.mysql.cj.protocol.ServerSession;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * 借出连接时核对 MySQL 会话变量，防止池内连接沿用上一家门店。
 */
public class MerchantDataSource extends HikariDataSource {
    // Hikari 独占借出物理连接，弱键不阻止已淘汰会话回收。仅本类负责写这三个变量。
    private final Map<ServerSession, SessionState> states = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * 完整的门店与审计上下文。
     * @param shop 未绑定时为零
     * @param actor 已认证员工或空
     * @param stockEdit 是否为库存编辑入口
     */
    private record SessionState(long shop, Long actor, boolean stockEdit) {}

    /**
     * 登录前员工查询按唯一账号查找。业务请求和定时任务先绑定门店，再开启事务。
     * @return 当前门店的数据库连接
     * @throws SQLException 初始化失败时关闭连接并拒绝查询
     */
    @Override
    public Connection getConnection() throws SQLException {
        return initialize(super.getConnection());
    }

    /**
     * 仅复用同一会话已成功写入的状态。初始化失败时先废弃记录再归还连接。
     * @param connection 本次借出的代理
     * @return 可用于当前请求的连接
     * @throws SQLException 会话变量写入失败
     */
    Connection initialize(Connection connection) throws SQLException {
        ServerSession session = null;
        try {
            session = sessionOf(connection);
            if (session == null) {
                // 本次无法识别时，不能让此前的状态在下次识别成功时误命中。
                states.clear();
            }
            var state = currentState();
            if (session != null && state.equals(states.get(session))) return connection;
            try (var statement = connection.createStatement()) {
                statement.execute("SET @life_shop=" + state.shop + ", @life_actor=" + state.actor
                        + ", @life_stock_edit=" + (state.stockEdit ? 1 : 0));
            }
            if (session != null) states.put(session, state);
            return connection;
        } catch (SQLException | RuntimeException failure) {
            if (session != null) states.remove(session);
            try {
                connection.close();
            } catch (SQLException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }

    /**
     * Hikari 校验与归还不重置用户变量。仅直接连接且禁用透明重连时使用驱动会话身份。
     * @param connection 本次借出的代理
     * @return 当前物理会话，不能确认时为空
     */
    private ServerSession sessionOf(Connection connection) {
        if (getConnectionTestQuery() != null) return null;
        try {
            if (!(connection.unwrap(Connection.class) instanceof ConnectionImpl mysql)) return null;
            var properties = mysql.getPropertySet();
            if (properties.getBooleanProperty(PropertyKey.autoReconnect).getValue()
                    || properties.getBooleanProperty(PropertyKey.autoReconnectForPools).getValue()) return null;
            return mysql.getSession().getServerSession();
        } catch (SQLException | RuntimeException unavailable) {
            return null;
        }
    }

    /**
     * 从已认证请求提取当前门店、员工和库存权限。
     * @return 本次借用要求的会话状态
     */
    private SessionState currentState() {
        Long shop = MerchantScope.current();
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
        return new SessionState(shop == null ? 0 : shop, actor, stockEdit);
    }
}
