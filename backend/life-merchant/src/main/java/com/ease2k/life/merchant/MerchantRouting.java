package com.ease2k.life.merchant;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/**
 * 保留外卖任务与 WebSocket 的原有注入契约，每次执行重新查询门店状态。
 */
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
public class MerchantRouting {
    private final JdbcTemplate db;

    /**
     * 停用门店仍需处理历史订单，不按开通状态过滤。
     * @return 定时任务门店查询
     */
    @Bean
    public Supplier<List<Long>> scheduledMerchants() {
        return () -> db.queryForList("SELECT shop_id FROM life_merchant ORDER BY shop_id", Long.class);
    }

    /**
     * 订单通知只发给同一启用门店的员工，避免连接建立后门店状态变化。
     * @return 员工与订单的归属校验
     */
    @Bean
    public BiPredicate<Long, String> orderRecipient() {
        return (employee, order) -> Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM life_employee e JOIN life_orders o USING(merchant_id) "
                + "JOIN life_merchant m ON m.shop_id=e.merchant_id WHERE e.id=? AND o.id=? AND m.enabled=1)",
                Boolean.class, employee, order));
    }
}
