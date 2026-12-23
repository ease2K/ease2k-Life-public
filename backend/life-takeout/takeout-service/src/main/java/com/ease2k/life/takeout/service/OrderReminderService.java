package com.ease2k.life.takeout.service;

import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.entity.Notification;
import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.exception.OrderBusinessException;
import com.ease2k.life.takeout.messaging.OrderMessages;
import com.ease2k.life.takeout.websocket.OrderNotice;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/**
 * 在同一事务内校验催单状态、保存通知并发布事件。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class OrderReminderService {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final String ORDER_REMINDER_KEY_PREFIX = "order:reminder:";
    private static final Duration ORDER_REMINDER_INTERVAL = Duration.ofSeconds(60);
    // 事务回滚时仅删除令牌匹配的催单记录，避免误删后续请求的限频键。
    private static final RedisScript<Long> RELEASE_REMINDER_LIMIT =
            RedisScript.of(new ClassPathResource("lua/order/release-reminder-limit.lua"), Long.class);

    private final OrderQueryService queryService;
    private final StringRedisTemplate stringRedisTemplate;
    private final OrderMessages orderMessages;
    private final NotificationService notificationService;

    /**
     * 客户催单
     * @param id
     */
    @Transactional
    public void remindOrder(Long id) {
        Orders order = queryService.requireOrder(id, BaseContext.requireCurrentId(), true);
        if (!Orders.TO_BE_CONFIRMED.equals(order.getStatus()) || !Orders.PAID.equals(order.getPayStatus())) {
            throw new OrderBusinessException(MessageConstant.ORDER_REMIND_NOT_ALLOWED);
        }

        String reminderKey = ORDER_REMINDER_KEY_PREFIX + id;
        String reminderToken = UUID.randomUUID().toString();
        Boolean accepted;
        try {
            accepted = stringRedisTemplate.opsForValue()
                    .setIfAbsent(reminderKey, reminderToken, ORDER_REMINDER_INTERVAL);
        } catch (DataAccessException ex) {
            log.warn("保存催单限频记录失败，订单 ID：{}", id, ex);
            throw new OrderBusinessException(MessageConstant.ORDER_REMIND_UNAVAILABLE);
        }
        if (!Boolean.TRUE.equals(accepted)) {
            throw new OrderBusinessException(MessageConstant.ORDER_REMIND_TOO_FREQUENT);
        }

        releaseReminderLimitOnRollback(reminderKey, reminderToken);
        OrderNotice notice = OrderNotice.reminder(order);
        notificationService.record(Notification.ORDER_REMINDER, order.getId(), notice.content(), LocalDateTime.now(BUSINESS_ZONE));
        // 在支付或催单事务中写入任务，关闭 RabbitMQ 时保留本地通知。
        orderMessages.notifyMerchant(notice);
    }

    /**
     * 仅在事务回滚时释放本次令牌，避免误删过期后其他请求的新限流记录。
     */
    private void releaseReminderLimitOnRollback(String reminderKey, String reminderToken) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    try {
                        stringRedisTemplate.execute(RELEASE_REMINDER_LIMIT, List.of(reminderKey), reminderToken);
                    } catch (DataAccessException ex) {
                        log.warn("事务已回滚，催单限频记录将在到期后清除，键：{}", reminderKey, ex);
                    }
                }
            }
        });
    }
}
