-- 仅在已完成多商户迁移的 Life 外卖副本执行一次。
SET @life_guard = IF(DATABASE() IN ('ease2k_life_takeout','p3_test'), 'SELECT 1', 'ABORT_WRONG_DATABASE');
PREPARE life_guard FROM @life_guard;
EXECUTE life_guard;
DEALLOCATE PREPARE life_guard;

-- 骑手复用员工身份。保留历史编号，员工被删除后不会再通过候选查询。
CREATE TABLE life_rider (
    employee_id BIGINT PRIMARY KEY,
    merchant_id BIGINT NOT NULL,
    district CHAR(6) NOT NULL DEFAULT '',
    capacity INT NOT NULL,
    online BOOLEAN NOT NULL DEFAULT FALSE,
    active_count INT NOT NULL DEFAULT 0,
    last_assigned DATETIME(6),
    CHECK (capacity BETWEEN 1 AND 10 AND active_count BETWEEN 0 AND capacity),
    KEY available (merchant_id,online,employee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 每单唯一。到期时间同时用于待派重试和接单倒计时，接单后清空。
CREATE TABLE life_delivery_task (
    order_id BIGINT PRIMARY KEY,
    merchant_id BIGINT NOT NULL,
    district CHAR(6) NOT NULL DEFAULT '',
    rider_id BIGINT,
    state ENUM('NEW','WAITING','OFFERED','ACCEPTED','PICKED','SELF','DONE','CANCELLED') NOT NULL,
    revision INT NOT NULL DEFAULT 0,
    due_at DATETIME(6),
    last_action VARCHAR(24) NOT NULL DEFAULT 'CREATE',
    KEY due (due_at,order_id),
    KEY board (merchant_id,state,order_id),
    KEY mine (rider_id,state)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE life_dispatch_log (
    order_id BIGINT NOT NULL,
    revision INT NOT NULL,
    merchant_id BIGINT NOT NULL,
    rider_id BIGINT,
    previous_rider BIGINT,
    actor_id BIGINT,
    action VARCHAR(24) NOT NULL,
    recorded_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (order_id,revision),
    KEY recent (merchant_id,recorded_at),
    KEY declined (order_id,rider_id,action)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

DELIMITER //
-- 下单时冻结区县。旧地址没有编码时只允许不限区县的骑手。
CREATE TRIGGER life_delivery_snapshot AFTER INSERT ON life_orders FOR EACH ROW
BEGIN
    IF NEW.status IN (1,2,3) THEN
        INSERT INTO life_delivery_task(order_id,merchant_id,district,state,due_at)
        VALUES(NEW.id,NEW.merchant_id,COALESCE((SELECT district_code FROM address_book
            WHERE id=NEW.address_book_id AND user_id=NEW.user_id AND district_code REGEXP '^[0-9]{6}$'),''),
            IF(NEW.status=3,'WAITING','NEW'),IF(NEW.status=3,NOW(6),NULL));
    END IF;
END//

-- 订单操作、骑手操作与后台超时完成共用一个事务边界，重试不重复扣减运力。
CREATE TRIGGER life_delivery_capacity AFTER UPDATE ON life_delivery_task FOR EACH ROW
BEGIN
    IF NEW.revision <> OLD.revision THEN
        IF OLD.state IN ('OFFERED','ACCEPTED','PICKED') THEN
            UPDATE life_rider SET active_count=active_count-1 WHERE employee_id=OLD.rider_id;
        END IF;
        IF NEW.state IN ('OFFERED','ACCEPTED','PICKED') THEN
            UPDATE life_rider SET active_count=active_count+1,
                last_assigned=IF(NEW.state='OFFERED',NOW(6),last_assigned) WHERE employee_id=NEW.rider_id;
        END IF;
        INSERT INTO life_dispatch_log(order_id,revision,merchant_id,rider_id,previous_rider,actor_id,action)
        VALUES(NEW.order_id,NEW.revision,NEW.merchant_id,COALESCE(NEW.rider_id,OLD.rider_id),
               OLD.rider_id,@life_actor,NEW.last_action);
    END IF;
END//

-- 商家沿用原派送按钮时接管任务。骑手先在同一事务写入 PICKED，再调用原履约服务。
CREATE TRIGGER life_delivery_transition AFTER UPDATE ON life_orders FOR EACH ROW
BEGIN
    IF NEW.status <> OLD.status AND NEW.status IN (3,4,5,6) THEN
        UPDATE life_delivery_task SET
            state=CASE NEW.status WHEN 3 THEN 'WAITING' WHEN 4 THEN 'SELF' WHEN 5 THEN 'DONE' ELSE 'CANCELLED' END,
            rider_id=IF(NEW.status=4,NULL,rider_id),
            due_at=IF(NEW.status=3,NOW(6),NULL),revision=revision+1,
            last_action=CASE NEW.status WHEN 3 THEN 'CONFIRM' WHEN 4 THEN 'SELF' WHEN 5 THEN 'DONE' ELSE 'CANCEL' END
        WHERE order_id=NEW.id AND NOT (NEW.status=4 AND state='PICKED');
    END IF;
END//
DELIMITER ;
