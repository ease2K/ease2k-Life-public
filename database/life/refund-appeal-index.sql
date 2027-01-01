-- Life 外卖库完成 order-refunds.sql 后执行一次，按申诉时间扫描平台售后统计。
ALTER TABLE life_order_refund ADD INDEX idx_refund_appealed_state_created (appealed_at, state, created_at);
