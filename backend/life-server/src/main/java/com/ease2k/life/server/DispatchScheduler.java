package com.ease2k.life.server;

import java.util.Objects;
import com.ease2k.life.takeout.authorization.MerchantScope;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 跨店只扫描到期编号，进入单笔事务前绑定订单所属门店。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class DispatchScheduler {
    private final JdbcTemplate db;
    private final RiderDispatch dispatch;

    /**
     * 单笔竞争失败交给下一轮重试，不影响本轮其他订单。
     */
    @Scheduled(fixedDelay = 5000, initialDelayString = "${life.dispatch.initial-delay:5000}")
    public void tick() {
        var due = db.queryForList("""
                SELECT merchant_id,order_id FROM life_delivery_task WHERE due_at<=NOW(6)
                ORDER BY due_at,order_id LIMIT 100
                """);
        for (var row : due) {
            long id = ((Number) Objects.requireNonNull(row.get("order_id"))).longValue();
            long shop = ((Number) Objects.requireNonNull(row.get("merchant_id"))).longValue();
            try {
                MerchantScope.within(shop, () -> {
                    dispatch.retry(id);
                    return null;
                });
            } catch (RuntimeException failure) {
                log.warn("订单 {} 派单失败，等待下轮重试", id, failure);
            }
        }
    }
}
