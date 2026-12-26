-- P37 仅在备份后的点评库执行一次。先核查孤立订单，旧单保留原状态且不设置支付期限，禁止自动处理。
SELECT o.id FROM tb_voucher_order o LEFT JOIN tb_voucher v ON v.id=o.voucher_id WHERE v.id IS NULL;
ALTER TABLE tb_voucher ADD valid_days INT NOT NULL DEFAULT 30;
ALTER TABLE tb_voucher_order
    ADD shop_id BIGINT UNSIGNED, ADD voucher_title VARCHAR(255),
    ADD pay_amount BIGINT, ADD actual_amount BIGINT, ADD valid_days INT,
    ADD pay_deadline DATETIME, ADD expire_time DATETIME, ADD verify_employee_id BIGINT,
    ADD cancel_reason VARCHAR(64), ADD refund_reason VARCHAR(255),
    ADD INDEX idx_status_pay_deadline(status,pay_deadline),
    ADD INDEX idx_status_expire_time(status,expire_time),
    ADD INDEX idx_shop_status_id(shop_id,status,id);
-- 旧券仅有当前目录信息，回填用于展示，不作为历史实付凭证。
UPDATE tb_voucher_order o JOIN tb_voucher v ON v.id=o.voucher_id
SET o.shop_id=v.shop_id,o.voucher_title=v.title,o.pay_amount=v.pay_value,
    o.actual_amount=v.actual_value,o.valid_days=v.valid_days;

CREATE TABLE tb_voucher_order_log (
    id BIGINT PRIMARY KEY AUTO_INCREMENT, order_id BIGINT NOT NULL,
    action VARCHAR(32) NOT NULL, before_status TINYINT, after_status TINYINT NOT NULL,
    operator_type VARCHAR(16) NOT NULL, operator_id BIGINT, amount BIGINT NOT NULL,
    request_id VARCHAR(80) NOT NULL UNIQUE, remark VARCHAR(255),
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_trade_history(order_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 每张订单只允许释放一次库存。保留完成记录供排查和重复投递核对。
CREATE TABLE tb_voucher_order_outbox (
    id BIGINT PRIMARY KEY AUTO_INCREMENT, order_id BIGINT NOT NULL,
    event_type VARCHAR(32) NOT NULL, event_key VARCHAR(80) NOT NULL UNIQUE,
    payload JSON NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    retry_count INT NOT NULL DEFAULT 0, next_retry_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error VARCHAR(255), create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX idx_trade_retry(status,next_retry_time,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
