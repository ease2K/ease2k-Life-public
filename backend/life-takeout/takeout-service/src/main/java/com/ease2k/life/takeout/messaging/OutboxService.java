package com.ease2k.life.takeout.messaging;

import com.ease2k.life.takeout.message.MessageEnvelope;
import com.ease2k.life.takeout.message.MessageEnvelope.Destination;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * 业务写入与消息入库共用事务，消费时按门店独立提交。
 */
@RequiredArgsConstructor
public class OutboxService {
    private static final int MAX_BYTES = 256 * 1024;
    private final OutboxMapper mapper;
    private final MessagingProperties settings;
    private final JsonMapper json;

    private final OrderRouting routing;
    private final org.springframework.transaction.support.TransactionTemplate consumption;

    /**
     * 强制加入业务事务，避免调用方只提交消息。
     * @param message 待发送的业务事件
     * @param type 中间件类型
     * @param target 逻辑目标名称
     * @param key 路由键
     * @throws IllegalArgumentException 消息大小或目标无效
     * @throws IllegalStateException 多店消息没有门店上下文
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void save(MessageEnvelope message, Destination type, String target, String key) {
        if (!settings.accepts(type) || invalid(target) || invalid(key)) {
            throw new IllegalArgumentException("消息目标未启用或路由不合法");
        }
        message = routing.outgoing(message);
        target = routing.name(target);
        String body = json.writeValueAsString(message);
        if (body.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("消息超过 256 KiB");
        }
        mapper.insert(message, type, target, key, body);
    }

    /**
     * 先恢复门店再开启独立事务，提交后才允许确认消费。
     * @param group 逻辑消费组名
     * @param body 消息正文
     * @param action 与去重记录一同提交的业务操作
     * @return 首次成功消费返回真，重复投递返回假
     * @throws IllegalArgumentException 消费组、消息或订单归属无效
     */
    public boolean consume(String group, String body, Consumer<MessageEnvelope> action) {
        if (invalid(group)) throw new IllegalArgumentException("消费组不合法");
        var message = decode(body);
        return routing.within(message, () -> consumption.execute(status -> {
            try {
                mapper.record(routing.name(group), message);
            } catch (DuplicateKeyException duplicate) {
                return false;
            }
            action.accept(message);
            return true;
        }));
    }

    /**
     * 统计重放只依赖 Redis 原子去重，不写数据库消费记录。
     * @param body Kafka 事件正文
     * @param action 统计处理
     * @throws IllegalArgumentException 消息或订单归属无效
     */
    void replay(String body, Consumer<MessageEnvelope> action) {
        var message = decode(body);
        routing.within(message, () -> {
            action.accept(message);
            return null;
        });
    }

    /**
     * 两种消费入口使用相同的消息大小限制。
     * @param body 消息正文
     * @return 非空消息
     * @throws IllegalArgumentException 消息为空或超限
     */
    private MessageEnvelope decode(String body) {
        if (body == null || body.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("消息大小不合法");
        }
        var message = json.readValue(body, MessageEnvelope.class);
        if (message == null) throw new IllegalArgumentException("消息不能为空");
        return message;
    }

    /**
     * 名称长度与消息表列保持一致。
     */
    private static boolean invalid(String value) {
        return value == null || value.isBlank() || value.length() > 128;
    }
}
