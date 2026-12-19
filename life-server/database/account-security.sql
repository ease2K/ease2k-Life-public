-- 仅在已完成多商户迁移的 Life 副本执行一次。DDL 会隐式提交，运行前应备份。
SET @life_guard = IF(DATABASE() IN ('ease2k_life_takeout','p3_test')
    AND EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='life_employee'),
    'SELECT 1', 'ABORT_WRONG_DATABASE');
PREPARE life_guard FROM @life_guard;
EXECUTE life_guard;
DEALLOCATE PREPARE life_guard;
SET NAMES utf8mb4;

-- 版本只递增，禁用后再启用不会恢复原令牌。旧账号首次使用新版时也须改密。
CREATE TABLE life_account_security (
    employee_id BIGINT PRIMARY KEY,
    revision BIGINT NOT NULL DEFAULT 1,
    must_change BOOLEAN NOT NULL DEFAULT TRUE,
    failures INT NOT NULL DEFAULT 0,
    window_start DATETIME, locked_until DATETIME,
    last_login DATETIME, last_ip VARCHAR(45),
    FOREIGN KEY (employee_id) REFERENCES life_employee(id) ON DELETE CASCADE
) ENGINE=InnoDB;
INSERT INTO life_account_security(employee_id) SELECT id FROM life_employee;

-- 平台账号事件归入 0，避免外键挂靠店看到平台改密记录。仅保留业务编号和数值变化，不关联外键，删除账号后仍可追溯。
CREATE TABLE life_audit (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    merchant_id BIGINT NOT NULL, actor_id BIGINT, action VARCHAR(40) NOT NULL,
    target_id BIGINT NOT NULL, detail VARCHAR(160), occurred_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    KEY idx_shop_time(merchant_id,occurred_at,id), KEY idx_actor_time(actor_id,occurred_at),
    KEY idx_action_time(action,occurred_at), KEY idx_time(occurred_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

DELIMITER //
CREATE TRIGGER security_employee_insert AFTER INSERT ON life_employee FOR EACH ROW
BEGIN
    INSERT INTO life_account_security(employee_id) VALUES(NEW.id);
    INSERT INTO life_audit(merchant_id,actor_id,action,target_id)
        VALUES(IF(NEW.permission_mask=32,0,NEW.merchant_id),@life_actor,'ACCOUNT_CREATE',NEW.id);
END//
CREATE TRIGGER security_employee_update AFTER UPDATE ON life_employee FOR EACH ROW
BEGIN
    IF NEW.status<>OLD.status OR BINARY NEW.password<>BINARY OLD.password THEN
        UPDATE life_account_security SET revision=revision+1 WHERE employee_id=NEW.id;
    END IF;
    IF NEW.status<>OLD.status THEN
        INSERT INTO life_audit(merchant_id,actor_id,action,target_id)
            VALUES(IF(NEW.permission_mask=32,0,NEW.merchant_id),@life_actor,IF(NEW.status=1,'ACCOUNT_ENABLE','ACCOUNT_DISABLE'),NEW.id);
    END IF;
    IF BINARY NEW.password<>BINARY OLD.password THEN
        -- 只有本人校验原密码后设置的新密码可以解除限制，管理员重置会清除临时锁。
        UPDATE life_account_security SET must_change=IF(@life_actor=NEW.id,0,1),failures=0,
            window_start=NULL,locked_until=NULL WHERE employee_id=NEW.id;
        INSERT INTO life_audit(merchant_id,actor_id,action,target_id)
            VALUES(IF(NEW.permission_mask=32,0,NEW.merchant_id),@life_actor,IF(@life_actor=NEW.id,'PASSWORD_CHANGE','PASSWORD_RESET'),NEW.id);
    END IF;
    IF NEW.permission_mask<>OLD.permission_mask THEN
        INSERT INTO life_audit(merchant_id,actor_id,action,target_id,detail)
            VALUES(IF(NEW.permission_mask=32,0,NEW.merchant_id),@life_actor,'PERMISSIONS',NEW.id,CONCAT(OLD.permission_mask,' → ',NEW.permission_mask));
    END IF;
END//
CREATE TRIGGER audit_employee_delete AFTER DELETE ON life_employee FOR EACH ROW
    INSERT INTO life_audit(merchant_id,actor_id,action,target_id) VALUES(IF(OLD.permission_mask=32,0,OLD.merchant_id),@life_actor,'ACCOUNT_DELETE',OLD.id)//
CREATE TRIGGER audit_shop_insert AFTER INSERT ON life_merchant FOR EACH ROW
    INSERT INTO life_audit(merchant_id,actor_id,action,target_id) VALUES(NEW.shop_id,@life_actor,'SHOP_OPEN',NEW.shop_id)//
CREATE TRIGGER audit_shop_update AFTER UPDATE ON life_merchant FOR EACH ROW
BEGIN
    IF NEW.enabled<>OLD.enabled THEN
        INSERT INTO life_audit(merchant_id,actor_id,action,target_id)
            VALUES(NEW.shop_id,@life_actor,IF(NEW.enabled,'SHOP_RESUME','SHOP_DISABLE'),NEW.shop_id);
    END IF;
END//
-- 自动扣减和取消回补由订单流水记录，仅审计后台主动调整的库存。
CREATE TRIGGER audit_stock_update AFTER UPDATE ON life_stock FOR EACH ROW
BEGIN
    IF @life_stock_edit=1 AND NEW.available<>OLD.available THEN
        INSERT INTO life_audit(merchant_id,actor_id,action,target_id,detail)
            VALUES(NEW.merchant_id,@life_actor,'STOCK',NEW.product_id,CONCAT(NEW.kind,' ',OLD.available,' → ',NEW.available));
    END IF;
END//
CREATE TRIGGER audit_dish_price AFTER UPDATE ON life_dish FOR EACH ROW
BEGIN
    IF NEW.price<>OLD.price THEN
        INSERT INTO life_audit(merchant_id,actor_id,action,target_id,detail)
            VALUES(NEW.merchant_id,@life_actor,'DISH_PRICE',NEW.id,CONCAT(OLD.price,' → ',NEW.price));
    END IF;
END//
CREATE TRIGGER audit_setmeal_price AFTER UPDATE ON life_setmeal FOR EACH ROW
BEGIN
    IF NEW.price<>OLD.price THEN
        INSERT INTO life_audit(merchant_id,actor_id,action,target_id,detail)
            VALUES(NEW.merchant_id,@life_actor,'SETMEAL_PRICE',NEW.id,CONCAT(OLD.price,' → ',NEW.price));
    END IF;
END//
-- 仅记录真实状态转换，同一笔订单重复回调不重复写日志。
CREATE TRIGGER audit_order_update AFTER UPDATE ON life_orders FOR EACH ROW
BEGIN
    IF NEW.status=6 AND OLD.status<>6 THEN
        INSERT INTO life_audit(merchant_id,actor_id,action,target_id)
            VALUES(NEW.merchant_id,@life_actor,'ORDER_CANCEL',NEW.id);
    END IF;
    IF NEW.pay_status=2 AND OLD.pay_status<>2 THEN
        INSERT INTO life_audit(merchant_id,actor_id,action,target_id,detail)
            VALUES(NEW.merchant_id,@life_actor,'REFUND',NEW.id,NEW.amount);
    END IF;
END//
DELIMITER ;
