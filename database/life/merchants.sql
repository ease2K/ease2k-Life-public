-- 只接受 Life 专用库或隔离测试库，防止误在原外卖项目执行。
SET @life_guard = IF(DATABASE() IN ('ease2k_life_takeout','p3_test'), 'SELECT 1', 'ABORT_WRONG_DATABASE');
PREPARE life_guard FROM @life_guard;
EXECUTE life_guard;
DEALLOCATE PREPARE life_guard;
-- 仅对 Life 外卖副本执行一次。原有业务行全部归入 25 号店。
CREATE TABLE life_merchant (
    shop_id BIGINT PRIMARY KEY,
    name VARCHAR(128) NOT NULL,
    address VARCHAR(255) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    CHECK (shop_id > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
INSERT INTO life_merchant VALUES (25,'ease2k-Takeout','武汉市洪山区南湖片区（虚拟餐厅）',1);

-- 只读当前连接的上下文，连接池每次借出时都要重设。未初始化的连接不匹配任何门店。
CREATE FUNCTION life_shop() RETURNS BIGINT NO SQL SQL SECURITY INVOKER RETURN @life_shop;

-- 不同版本的旧库使用不同索引名称，按列查找，避免误删复合索引。
DELIMITER //
CREATE PROCEDURE life_migrate(IN tbl VARCHAR(40), IN scope_filter VARCHAR(180))
BEGIN
    DECLARE old_index VARCHAR(80);
    DECLARE data_table VARCHAR(64);
    SET data_table = CONCAT('life_',tbl);
    SET @ddl = CONCAT('RENAME TABLE ',tbl,' TO ',data_table);
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
    SET @ddl = CONCAT('ALTER TABLE ',data_table,' ADD merchant_id BIGINT NOT NULL DEFAULT 25, ADD INDEX idx_merchant (merchant_id), ADD FOREIGN KEY (merchant_id) REFERENCES life_merchant(shop_id)');
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
    IF tbl IN ('category','dish','setmeal') THEN
        SELECT index_name INTO old_index FROM information_schema.statistics
            WHERE table_schema=DATABASE() AND table_name=data_table AND non_unique=0
            GROUP BY index_name HAVING COUNT(*)=1 AND MAX(column_name)='name' LIMIT 1;
        SET @ddl = CONCAT('ALTER TABLE ',data_table,IF(old_index IS NULL,'',CONCAT(' DROP INDEX `',old_index,'`,')),' ADD UNIQUE KEY uk_merchant_name(merchant_id,name)');
        PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
    END IF;
    SET @ddl = CONCAT('CREATE ALGORITHM=MERGE SQL SECURITY INVOKER VIEW ',tbl,' AS SELECT * FROM ',data_table,' WHERE ',scope_filter,' WITH CASCADED CHECK OPTION');
    PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
END//
DELIMITER ;
-- 登录和 WebSocket 在识别员工前需要按全局唯一账号查询，门店操作只见本店。
CALL life_migrate('employee','merchant_id=life_shop() OR life_shop()=0');
CALL life_migrate('category','merchant_id=life_shop()');
CALL life_migrate('dish','merchant_id=life_shop()');
CALL life_migrate('dish_flavor','merchant_id=life_shop()');
CALL life_migrate('setmeal','merchant_id=life_shop()');
CALL life_migrate('setmeal_dish','merchant_id=life_shop()');
CALL life_migrate('setmeal_drink_option','merchant_id=life_shop()');
CALL life_migrate('shopping_cart','merchant_id=life_shop()');
CALL life_migrate('orders','merchant_id=life_shop()');
CALL life_migrate('order_detail','merchant_id=life_shop()');
CALL life_migrate('notification','merchant_id=life_shop()');
DROP PROCEDURE life_migrate;

-- 门店字段始终由服务端绑定。批量写入、旧版 Mapper 和新接口遵守同一规则。
CREATE TRIGGER scope_employee BEFORE INSERT ON life_employee FOR EACH ROW SET NEW.merchant_id = life_shop();
CREATE TRIGGER scope_category BEFORE INSERT ON life_category FOR EACH ROW SET NEW.merchant_id = life_shop();
CREATE TRIGGER scope_dish BEFORE INSERT ON life_dish FOR EACH ROW SET NEW.merchant_id = life_shop();
CREATE TRIGGER scope_dish_flavor BEFORE INSERT ON life_dish_flavor FOR EACH ROW SET NEW.merchant_id = life_shop();
CREATE TRIGGER scope_setmeal BEFORE INSERT ON life_setmeal FOR EACH ROW SET NEW.merchant_id = life_shop();
CREATE TRIGGER scope_setmeal_dish BEFORE INSERT ON life_setmeal_dish FOR EACH ROW SET NEW.merchant_id = life_shop();
CREATE TRIGGER scope_setmeal_drink_option BEFORE INSERT ON life_setmeal_drink_option FOR EACH ROW SET NEW.merchant_id = life_shop();
CREATE TRIGGER scope_shopping_cart BEFORE INSERT ON life_shopping_cart FOR EACH ROW SET NEW.merchant_id = life_shop();
CREATE TRIGGER scope_orders BEFORE INSERT ON life_orders FOR EACH ROW SET NEW.merchant_id = life_shop();
CREATE TRIGGER scope_order_detail BEFORE INSERT ON life_order_detail FOR EACH ROW SET NEW.merchant_id = life_shop();
CREATE TRIGGER scope_notification BEFORE INSERT ON life_notification FOR EACH ROW SET NEW.merchant_id = life_shop();

-- 按首次下单统计各店新增顾客，登录和地址簿继续属于 Life 用户。
CREATE VIEW merchant_customer AS
    SELECT user_id AS id, MIN(order_time) AS create_time FROM orders GROUP BY user_id;
CREATE INDEX idx_order_merchant_user ON life_orders(merchant_id,user_id,order_time);
CREATE INDEX idx_order_merchant_status ON life_orders(merchant_id,status,order_time);
CREATE INDEX idx_cart_merchant_user ON life_shopping_cart(merchant_id,user_id,id);

-- 库存单位为直接销售的一份菜品或套餐，-1 表示不限量，历史商品默认不限。
CREATE TABLE life_stock (
    merchant_id BIGINT NOT NULL, kind ENUM('dish','setmeal') NOT NULL, product_id BIGINT NOT NULL,
    available BIGINT NOT NULL DEFAULT -1, CHECK (available >= -1),
    PRIMARY KEY(merchant_id,kind,product_id)
) ENGINE=InnoDB;
INSERT INTO life_stock SELECT merchant_id,'dish',id,-1 FROM life_dish;
INSERT INTO life_stock SELECT merchant_id,'setmeal',id,-1 FROM life_setmeal;
CREATE TRIGGER stock_dish AFTER INSERT ON life_dish FOR EACH ROW
    INSERT INTO life_stock VALUES(NEW.merchant_id,'dish',NEW.id,-1);
CREATE TRIGGER stock_setmeal AFTER INSERT ON life_setmeal FOR EACH ROW
    INSERT INTO life_stock VALUES(NEW.merchant_id,'setmeal',NEW.id,-1);
CREATE TABLE life_reservation (
    order_id BIGINT NOT NULL, detail_id BIGINT NOT NULL, merchant_id BIGINT NOT NULL,
    kind ENUM('dish','setmeal') NOT NULL, product_id BIGINT NOT NULL, quantity INT NOT NULL,
    PRIMARY KEY(order_id,detail_id)
) ENGINE=InnoDB;
DELIMITER //
-- 与订单明细在同一事务内扣减，任一商品不足时整笔订单和购物袋清理都回滚。
CREATE TRIGGER life_reserve AFTER INSERT ON life_order_detail FOR EACH ROW
BEGIN
    DECLARE sku BIGINT;
    DECLARE item_kind VARCHAR(10);
    DECLARE remaining BIGINT DEFAULT NULL;
    SET sku = COALESCE(NEW.dish_id,NEW.setmeal_id);
    SET item_kind = IF(NEW.dish_id IS NULL,'setmeal','dish');
    SELECT available INTO remaining FROM life_stock
        WHERE merchant_id=NEW.merchant_id AND kind=item_kind AND product_id=sku FOR UPDATE;
    IF remaining IS NULL OR NEW.number<=0 OR (remaining<>-1 AND remaining<NEW.number) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='LIFE_STOCK_SHORTAGE';
    END IF;
    IF remaining<>-1 THEN
        UPDATE life_stock SET available=available-NEW.number
            WHERE merchant_id=NEW.merchant_id AND kind=item_kind AND product_id=sku;
        INSERT INTO life_reservation VALUES (NEW.order_id,NEW.id,NEW.merchant_id,item_kind,sku,NEW.number);
    END IF;
END//
-- 用户取消、商家拒单和超时取消都进入状态 6。仅回补实际扣过的份数，历史订单不回补。
CREATE TRIGGER life_return AFTER UPDATE ON life_orders FOR EACH ROW
BEGIN
    IF NEW.status=6 AND OLD.status<>6 THEN
        UPDATE life_stock s JOIN (
            SELECT merchant_id,kind,product_id,SUM(quantity) AS qty FROM life_reservation
            WHERE order_id=NEW.id AND merchant_id=NEW.merchant_id GROUP BY merchant_id,kind,product_id
        ) r USING(merchant_id,kind,product_id)
        SET s.available=s.available+r.qty WHERE s.available>=0;
    END IF;
    IF NEW.status IN (5,6) AND NEW.status<>OLD.status THEN
        DELETE FROM life_reservation WHERE order_id=NEW.id AND merchant_id=NEW.merchant_id;
    END IF;
END//
DELIMITER ;

-- 删除商品时清理可售库存，订单明细仍保留当时的商品快照。
CREATE TRIGGER remove_dish_stock AFTER DELETE ON life_dish FOR EACH ROW
    DELETE FROM life_stock WHERE merchant_id=OLD.merchant_id AND kind='dish' AND product_id=OLD.id;
CREATE TRIGGER remove_setmeal_stock AFTER DELETE ON life_setmeal FOR EACH ROW
    DELETE FROM life_stock WHERE merchant_id=OLD.merchant_id AND kind='setmeal' AND product_id=OLD.id;
