-- 只接受 Life 专用库或隔离测试库，防止误在原外卖项目执行。
SET @life_guard = IF(DATABASE() IN ('ease2k_life_takeout','p3_test'), 'SELECT 1', 'ABORT_WRONG_DATABASE');
PREPARE life_guard FROM @life_guard;
EXECUTE life_guard;
DEALLOCATE PREPARE life_guard;
-- 活动金额统一用分，活动发布后不修改面额和门槛。时间统一为北京时间。
CREATE TABLE life_coupon (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    merchant_id BIGINT NOT NULL,
    minimum INT NOT NULL,
    discount INT NOT NULL,
    starts DATETIME NOT NULL,
    expires DATETIME NOT NULL,
    FOREIGN KEY (merchant_id) REFERENCES life_merchant(shop_id),
    CHECK (minimum >= discount AND discount > 0 AND starts < expires)
) ENGINE=InnoDB;

-- 一人一券。领取时保存面额，取消后保留最近一次订单号以便追溯。
CREATE TABLE life_coupon_claim (
    coupon_id BIGINT NOT NULL,
    review_user BIGINT NOT NULL,
    minimum INT NOT NULL,
    discount INT NOT NULL,
    state ENUM('AVAILABLE','LOCKED','USED','RETURNED') NOT NULL DEFAULT 'AVAILABLE',
    order_number VARCHAR(64) UNIQUE,
    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CHECK (minimum >= discount AND discount > 0),
    PRIMARY KEY (coupon_id,review_user),
    INDEX (review_user,state),
    FOREIGN KEY (coupon_id) REFERENCES life_coupon(id)
) ENGINE=InnoDB;

-- 所有取消路径（含拒单和超时）都以订单终态为准，和订单一起提交或回滚。
DELIMITER //
CREATE TRIGGER life_coupon_transition AFTER UPDATE ON life_orders FOR EACH ROW
BEGIN
    IF NEW.status=6 AND OLD.status<>6 THEN
        UPDATE life_coupon_claim SET state='RETURNED'
        WHERE order_number=NEW.number AND state IN ('LOCKED','USED');
    ELSEIF NEW.pay_status=1 AND OLD.pay_status=0 THEN
        UPDATE life_coupon_claim SET state='USED'
        WHERE order_number=NEW.number AND state='LOCKED';
    END IF;
END//
DELIMITER ;

-- 仅给已开通的两家演示门店提供一年期活动。
INSERT INTO life_coupon(merchant_id,minimum,discount,starts,expires)
SELECT shop_id,IF(shop_id=2,600,2000),IF(shop_id=2,100,300),
       UTC_TIMESTAMP()+INTERVAL 8 HOUR,UTC_TIMESTAMP()+INTERVAL 8 HOUR+INTERVAL 1 YEAR
FROM life_merchant WHERE shop_id IN (2,25);
