package com.ease2k.life.takeout.websocket;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.constant.JwtClaimsConstant;
import com.ease2k.life.takeout.properties.JwtProperties;
import com.ease2k.life.takeout.service.EmployeeService;
import com.ease2k.life.takeout.utils.JwtUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * 给已通过员工认证的管理端连接推送订单通知。
 */
@Slf4j
@Component
public class WebSocketServer extends TextWebSocketHandler {

    // 异步发送时根据订单和员工的实际归属筛选，不能依赖已结束的 HTTP 请求。
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private java.util.function.BiPredicate<Long, String> orderRecipient;

    // 由集群宿主选择广播通道，独立部署只发送本机连接。
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @Qualifier("clusterOrderRelay")
    private java.util.function.Consumer<OrderNotice> relay;

    private final Map<String, Connection> connections = new ConcurrentHashMap<>();
    private final JwtProperties jwtProperties;
    private final EmployeeService employeeService;
    private final JsonMapper jsonMapper;
    private final Executor executor;

    public WebSocketServer(JwtProperties jwtProperties, EmployeeService employeeService,
                           JsonMapper jsonMapper, @Qualifier("orderNotificationExecutor") Executor executor) {
        this.jwtProperties = jwtProperties;
        this.employeeService = employeeService;
        this.jsonMapper = jsonMapper;
        this.executor = executor;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        session.setTextMessageSizeLimit(2048);
        connections.put(session.getId(), new Connection(session));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        Connection connection = connections.get(session.getId());
        if (connection == null || connection.employee != null) {
            return;
        }

        // 浏览器连接成功后用第一条消息提交员工令牌。
        EmployeeSession employee;
        try {
            Claims claims = JwtUtil.parseJWT(jwtProperties.getAdminSecretKey(), message.getPayload());
            Long employeeId = Long.valueOf(String.valueOf(claims.get(JwtClaimsConstant.EMP_ID)));
            String version = claims.get("credentialVersion", String.class);
            if (claims.getExpiration() == null || !Instant.now().isBefore(connection.authenticationDeadline)
                    || !canReceiveOrders(employeeId, version)) {
                closeConnection(connection, CloseStatus.POLICY_VIOLATION);
                return;
            }
            employee = new EmployeeSession(employeeId, version, claims.getExpiration().toInstant());
        } catch (JwtException | IllegalArgumentException ex) {
            closeConnection(connection, CloseStatus.POLICY_VIOLATION);
            return;
        }

        connection.employee = employee;
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        connections.remove(session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        Connection connection = connections.get(session.getId());
        if (connection != null) {
            closeConnection(connection, CloseStatus.SERVER_ERROR);
        }
    }

    /**
     * 事务成功提交后才发送通知，网络发送交给单独的线程。
     * @param notice 新订单或催单
     */
    @TransactionalEventListener
    public void afterOrderCommit(OrderNotice notice) {
        if (relay != null) relay.accept(notice);
        deliverLocal(notice);
    }

    /**
     * 本机连接异步发送，订阅端不再转发同一通知。
     * @param notice 已提交的通知
     */
    public void deliverLocal(OrderNotice notice) {
        try {
            executor.execute(() -> broadcast(notice, false));
        } catch (RejectedExecutionException ex) {
            log.warn("订单通知队列已满，订单 ID：{}，类型：{}", notice.orderId(), notice.type());
        }
    }

    /**
     * MQ 消费线程直接广播，远端通知交给宿主在消费事务提交后转发。
     * @param notice 已通过订单状态检查的消息
     */
    public void broadcast(OrderNotice notice) {
        broadcast(notice, true);
        if (relay != null) relay.accept(notice);
    }

    /**
     * MQ 模式先完成权限查询再发送，避免重试时重复响铃。
     * @param notice 订单通知
     * @param precheck 查询失败时是否交由消息队列重试
     */
    private void broadcast(OrderNotice notice, boolean precheck) {
        TextMessage message = new TextMessage(jsonMapper.writeValueAsString(notice));
        Map<EmployeeSession, Boolean> allowedEmployees = new HashMap<>();
        var recipients = new java.util.ArrayList<Connection>();
        for (Connection connection : connections.values()) {
            EmployeeSession employee = connection.employee;
            if (employee == null) {
                continue;
            }
            if (!Instant.now().isBefore(employee.expiresAt())) {
                closeConnection(connection, CloseStatus.POLICY_VIOLATION);
                continue;
            }
            try {
                // MQ 事务只能查询本店员工。先跳过其他门店，避免把不可见的有效连接误判为失效。
                if (orderRecipient != null && !orderRecipient.test(employee.id(), notice.orderId())) continue;
                if (allowedEmployees.computeIfAbsent(employee, e -> canReceiveOrders(e.id(), e.version()))) {
                    recipients.add(connection);
                } else {
                    closeConnection(connection, CloseStatus.POLICY_VIOLATION);
                }
            } catch (RuntimeException ex) {
                if (precheck) throw ex;
                log.warn("订单通知发送失败，订单 ID：{}，员工 ID：{}", notice.orderId(), employee.id(), ex);
            }
        }
        for (Connection recipient : recipients) {
            if (Instant.now().isBefore(recipient.employee.expiresAt())) {
                send(recipient, message);
            }
        }
    }

    /**
     * 连接认证和推送前均核对权限，重置密码后旧连接不能沿用新连接的授权。
     * @param employeeId 员工编号
     * @param version 登录时的凭据版本
     * @return 是否仍允许接收订单
     */
    private boolean canReceiveOrders(Long employeeId, String version) {
        var access = employeeService.getEnabledAccess(employeeId);
        return AdminPermission.ORDER_VIEW.allows(access) && !access.isMustChange()
                && (access.getSessionVersion() == null || access.getSessionVersion().equals(version));
    }

    /**
     * 清理认证超时的连接，并向有效连接发送心跳。
     */
    public void maintainConnections() {
        if (connections.isEmpty()) {
            return;
        }
        try {
            executor.execute(this::checkConnections);
        } catch (RejectedExecutionException ex) {
            log.debug("订单通知线程繁忙，跳过本次 WebSocket 心跳");
        }
    }

    /**
     * 空闲连接也要及时响应强制下线，权限读取失败时关闭当前连接。
     */
    private void checkConnections() {
        Instant now = Instant.now();
        for (Connection connection : connections.values()) {
            EmployeeSession employee = connection.employee;
            Instant deadline = employee == null ? connection.authenticationDeadline : employee.expiresAt();
            if (!now.isBefore(deadline)) {
                closeConnection(connection, CloseStatus.POLICY_VIOLATION);
            } else if (employee != null) {
                try {
                    if (canReceiveOrders(employee.id(), employee.version())) send(connection, new PingMessage());
                    else closeConnection(connection, CloseStatus.POLICY_VIOLATION);
                } catch (RuntimeException failure) {
                    closeConnection(connection, CloseStatus.SERVER_ERROR);
                }
            }
        }
    }

    private void send(Connection connection, WebSocketMessage<?> message) {
        try {
            connection.session.sendMessage(message);
        } catch (IOException | RuntimeException ex) {
            log.debug("WebSocket 发送失败，会话 ID：{}", connection.session.getId(), ex);
            closeConnection(connection, CloseStatus.SESSION_NOT_RELIABLE);
        }
    }

    private void closeConnection(Connection connection, CloseStatus status) {
        if (connections.remove(connection.session.getId(), connection)) {
            try {
                connection.session.close(status);
            } catch (IOException ex) {
                log.debug("WebSocket 关闭失败，会话 ID：{}", connection.session.getId(), ex);
            }
        }
    }

    private static final class Connection {
        private final ConcurrentWebSocketSessionDecorator session;
        private final Instant authenticationDeadline = Instant.now().plusSeconds(10);
        private volatile EmployeeSession employee;

        private Connection(WebSocketSession session) {
            this.session = new ConcurrentWebSocketSessionDecorator(session, 5_000, 64 * 1024);
        }
    }

    /**
     * 保存连接认证时的会话信息。
     * @param id 员工编号
     * @param version 登录凭据版本
     * @param expiresAt 令牌到期时间
     */
    private record EmployeeSession(Long id, String version, Instant expiresAt) {
    }
}
