-- 仅在已完成多商户迁移的 Life 外卖副本执行一次。
SET @life_guard = IF(DATABASE() IN ('ease2k_life_takeout','p3_test'), 'SELECT 1', 'ABORT_WRONG_DATABASE');
PREPARE life_guard FROM @life_guard;
EXECUTE life_guard;
DEALLOCATE PREPARE life_guard;

-- 售后与履约分开。每单最多一笔，退款金额按元保存，批准即完成模拟退款。
CREATE TABLE life_order_refund (
    order_id BIGINT PRIMARY KEY,
    merchant_id BIGINT NOT NULL,
    amount DECIMAL(12,2) NOT NULL,
    reason VARCHAR(300) NOT NULL,
    state ENUM('PENDING','REJECTED','APPEALED','REFUNDED','CLOSED') NOT NULL,
    created_at DATETIME(3) NOT NULL,
    merchant_note VARCHAR(300), merchant_by BIGINT, merchant_at DATETIME(3),
    appeal VARCHAR(300), appealed_at DATETIME(3),
    platform_note VARCHAR(300), platform_by BIGINT, platform_at DATETIME(3),
    CHECK (amount > 0),
    FOREIGN KEY (order_id) REFERENCES life_orders(id),
    FOREIGN KEY (merchant_id) REFERENCES life_merchant(shop_id),
    INDEX idx_merchant_refund (merchant_id,state,created_at),
    INDEX idx_platform_refund (state,appealed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
