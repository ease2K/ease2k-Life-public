-- 先执行 shop-submissions.sql。升级期间暂停点评店铺和申请写入，避免回填与新写入交叉。
SET @name_guard = IF(DATABASE() IN ('ease2k_life_review','review_sale_test'), 'SELECT 1', 'ABORT_WRONG_DATABASE');
PREPARE name_guard FROM @name_guard;
EXECUTE name_guard;
DEALLOCATE PREPARE name_guard;

-- 在整个目录内忽略首尾空白和大小写。保留历史重名，最后一份占用释放后才能重新使用。
CREATE TABLE tb_shop_name (
    name VARCHAR(128) NOT NULL PRIMARY KEY,
    claims BIGINT UNSIGNED NOT NULL DEFAULT 1
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

INSERT INTO tb_shop_name(name,claims)
SELECT name_key,COUNT(*) FROM (
    SELECT REGEXP_REPLACE(name,'^[[:space:]]+|[[:space:]]+$','') COLLATE utf8mb4_0900_as_ci AS name_key FROM tb_shop
    UNION ALL
    SELECT REGEXP_REPLACE(name,'^[[:space:]]+|[[:space:]]+$','') COLLATE utf8mb4_0900_as_ci
    FROM tb_shop_submission WHERE state=2
) occupied GROUP BY name_key;

-- 正式店铺的所有写入路径共享同一主键，包括旧版服务；重复时整条语句回滚。
CREATE TRIGGER life_shop_name_insert AFTER INSERT ON tb_shop FOR EACH ROW
    INSERT INTO tb_shop_name(name) VALUES(REGEXP_REPLACE(NEW.name,'^[[:space:]]+|[[:space:]]+$',''));

DELIMITER //
CREATE TRIGGER life_shop_name_update AFTER UPDATE ON tb_shop FOR EACH ROW
BEGIN
    DECLARE previous_name VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci;
    DECLARE next_name VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci;
    -- 评价计数或商圈变化时无需触碰名称表。
    IF BINARY OLD.name <> BINARY NEW.name THEN
        SET previous_name = REGEXP_REPLACE(OLD.name,'^[[:space:]]+|[[:space:]]+$','');
        SET next_name = REGEXP_REPLACE(NEW.name,'^[[:space:]]+|[[:space:]]+$','');
        IF previous_name <> next_name THEN
            INSERT INTO tb_shop_name(name) VALUES(next_name);
            UPDATE tb_shop_name SET claims=claims-1 WHERE name=previous_name;
            DELETE FROM tb_shop_name WHERE name=previous_name AND claims=0;
        END IF;
    END IF;
END//

CREATE TRIGGER life_shop_name_delete AFTER DELETE ON tb_shop FOR EACH ROW
BEGIN
    DECLARE previous_name VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci;
    SET previous_name = REGEXP_REPLACE(OLD.name,'^[[:space:]]+|[[:space:]]+$','');
    UPDATE tb_shop_name SET claims=claims-1 WHERE name=previous_name;
    DELETE FROM tb_shop_name WHERE name=previous_name AND claims=0;
END//
DELIMITER ;
