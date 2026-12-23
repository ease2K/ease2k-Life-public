-- 仅在已完成多商户迁移的 Life 外卖副本执行一次。
SET @life_guard = IF(DATABASE() IN ('ease2k_life_takeout','p3_test'), 'SELECT 1', 'ABORT_WRONG_DATABASE');
PREPARE life_guard FROM @life_guard;
EXECUTE life_guard;
DEALLOCATE PREPARE life_guard;

-- 订单主键同时限制一单一评。回复保留员工编号，账号停用或删除不影响历史内容。
CREATE TABLE life_order_review (
    order_id BIGINT PRIMARY KEY,
    merchant_id BIGINT NOT NULL,
    rating TINYINT NOT NULL,
    content VARCHAR(300) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    reply VARCHAR(300),
    replied_at DATETIME(3),
    replied_by BIGINT,
    FOREIGN KEY (order_id) REFERENCES life_orders(id),
    FOREIGN KEY (merchant_id) REFERENCES life_merchant(shop_id),
    CHECK (rating BETWEEN 1 AND 5 AND CHAR_LENGTH(TRIM(content)) > 0),
    CHECK ((reply IS NULL AND replied_at IS NULL AND replied_by IS NULL)
        OR (reply IS NOT NULL AND CHAR_LENGTH(TRIM(reply)) > 0 AND replied_at IS NOT NULL AND replied_by IS NOT NULL)),
    KEY idx_review_shop_time(merchant_id, created_at, order_id),
    KEY idx_review_shop_rating(merchant_id, rating)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
