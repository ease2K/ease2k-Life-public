package com.ease2k.life.server;

import com.ease2k.life.server.controller.admin.MerchantController;
import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.entity.Employee;
import com.ease2k.life.takeout.interceptor.JwtTokenAdminInterceptor;
import com.mysql.cj.NativeSession;
import com.mysql.cj.conf.PropertyKey;
import com.mysql.cj.jdbc.ConnectionImpl;
import com.mysql.cj.jdbc.JdbcPropertySetImpl;
import com.mysql.cj.protocol.ServerSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

/**
 * 模拟池代理轮换、物理会话替换和初始化失败，核对实际发送的 SET。
 */
class MerchantDataSourceTest {
    private final MerchantDataSource source = new MerchantDataSource();
    private final ConnectionImpl physical = mock();
    private final Statement statement = mock();
    private final NativeSession driver = mock();
    private final JdbcPropertySetImpl properties = new JdbcPropertySetImpl();

    /**
     * 每次借出新代理，底层沿用相同驱动。
     * @return 模拟连接
     * @throws SQLException JDBC 模拟失败
     */
    private Connection borrow() throws SQLException {
        Connection proxy = mock();
        when(proxy.unwrap(Connection.class)).thenReturn(physical);
        when(proxy.createStatement()).thenReturn(statement);
        when(physical.getPropertySet()).thenReturn(properties);
        when(physical.getSession()).thenReturn(driver);
        return proxy;
    }

    /**
     * 清除本次模拟的线程身份。
     */
    @AfterEach
    void cleanup() {
        RequestContextHolder.resetRequestAttributes();
        MerchantScope.bind(null);
        source.close();
    }

    /**
     * 仅相同三元组和相同会话省略往返，员工退出后恢复空身份。
     * @throws Exception 模拟请求或借用失败
     */
    @Test
    void reuseOnlyMatchingSession() throws Exception {
        when(driver.getServerSession()).thenReturn(mock(ServerSession.class));
        MerchantScope.bind(2L);
        source.initialize(borrow());
        source.initialize(borrow());
        MerchantScope.bind(3L);
        source.initialize(borrow());
        var request = new MockHttpServletRequest();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        var employee = new Employee();
        employee.setId(42L);
        request.setAttribute(JwtTokenAdminInterceptor.EMPLOYEE_ACCESS_ATTRIBUTE, employee);
        source.initialize(borrow());
        request.setAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE, new HandlerMethod(
                mock(MerchantController.class), MerchantController.class.getMethod("update", MerchantController.Edit.class)));
        source.initialize(borrow());
        source.initialize(borrow());
        when(driver.getServerSession()).thenReturn(mock(ServerSession.class));
        source.initialize(borrow());
        RequestContextHolder.resetRequestAttributes();
        source.initialize(borrow());
        verify(statement).execute("SET @life_shop=2, @life_actor=null, @life_stock_edit=0");
        verify(statement, times(2)).execute("SET @life_shop=3, @life_actor=null, @life_stock_edit=0");
        verify(statement).execute("SET @life_shop=3, @life_actor=42, @life_stock_edit=0");
        verify(statement, times(2)).execute("SET @life_shop=3, @life_actor=42, @life_stock_edit=1");
    }

    /**
     * 切店写入失败后即使回到原门店也必须重设。
     * @throws SQLException JDBC 模拟失败
     */
    @Test
    void failedSetDiscardsState() throws SQLException {
        when(driver.getServerSession()).thenReturn(mock(ServerSession.class));
        when(statement.execute(anyString())).thenReturn(false).thenThrow(new SQLException()).thenReturn(false);
        source.initialize(borrow());
        MerchantScope.bind(2L);
        var failed = borrow();
        assertThrows(SQLException.class, () -> source.initialize(failed));
        verify(failed).close();
        MerchantScope.bind(null);
        source.initialize(borrow());
        verify(statement, times(3)).execute(anyString());
    }

    /**
     * 无法识别、非 MySQL 和允许透明重连时均不复用历史状态。
     * @throws SQLException JDBC 模拟失败
     */
    @Test
    void uncertainSessionAlwaysSets() throws SQLException {
        when(driver.getServerSession()).thenReturn(mock(ServerSession.class));
        source.initialize(borrow());
        var unknown = borrow();
        when(unknown.unwrap(Connection.class)).thenThrow(new SQLException()).thenReturn(mock(Connection.class));
        source.initialize(unknown);
        source.initialize(unknown);
        source.initialize(borrow());
        properties.getBooleanProperty(PropertyKey.autoReconnect).setValue(true);
        source.initialize(borrow());
        source.initialize(borrow());
        verify(statement, times(6)).execute(anyString());
    }
}
