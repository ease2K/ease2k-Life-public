package com.ease2k.life.server;

import com.ease2k.life.takeout.websocket.OrderNotice;
import com.ease2k.life.takeout.websocket.WebSocketServer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * 模拟两个节点共用频道，检查事务时机、回声过滤和过期通知。
 */
class ClusterOrderRelayTest {
    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<WebSocketServer> sockets = mock(ObjectProvider.class);
    private final ClusterOrderRelay sender = new ClusterOrderRelay(redis, db, sockets, 9);
    private final ClusterOrderRelay receiver = new ClusterOrderRelay(redis, db, sockets, 9);

    /**
     * 仅发送订单标识，从接收端数据库恢复真实订单号，跳过自己的消息和已处理订单。
     */
    @Test
    void broadcastsOnlyCommittedPendingOrders() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            sender.accept(new OrderNotice(2, "31", "不应离开实例"));
            verifyNoInteractions(redis);
            TransactionSynchronizationManager.getSynchronizations().getFirst().afterCommit();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        var payload = ArgumentCaptor.forClass(String.class);
        verify(redis).convertAndSend(eq("life:9:orders:v1"), payload.capture());
        assertThat(payload.getValue()).matches("[0-9a-f-]{36}:2:31");
        sender.receive(payload.getValue());
        receiver.receive("无效");
        verifyNoInteractions(db, sockets);
        when(db.queryForList(anyString(), eq(String.class), eq(31L), eq(2), eq(1)))
                .thenReturn(List.of()).thenReturn(List.of("A01"));
        receiver.receive(payload.getValue());
        verifyNoInteractions(sockets);
        var server = mock(WebSocketServer.class);
        when(sockets.getObject()).thenReturn(server);
        receiver.receive(payload.getValue());
        verify(server).deliverLocal(new OrderNotice(2, "31", "顾客正在催单，订单号：A01"));
    }

    /**
     * 消费事务回滚时不发布，提交后 Redis 断线不向订单调用方传播失败。
     */
    @Test
    void handlesRollbackAndDisconnect() {
        var notice = new OrderNotice(1, "31", "");
        TransactionSynchronizationManager.initSynchronization();
        try {
            sender.accept(notice);
            TransactionSynchronizationManager.getSynchronizations().getFirst().afterCompletion(1);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
        verifyNoInteractions(redis);
        when(redis.convertAndSend(anyString(), anyString())).thenThrow(new IllegalStateException());
        sender.accept(notice);
        verify(redis).convertAndSend(eq("life:9:orders:v1"), endsWith(":1:31"));
    }
}
