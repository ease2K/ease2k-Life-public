-- 先导入点评基础表，仅在指定的点评库执行。
SET @library_guard = IF(DATABASE() IN ('ease2k_life_review','ease2k_review','review_sale_test'),
    'SELECT 1', 'ABORT_WRONG_DATABASE');
PREPARE library_guard FROM @library_guard;
EXECUTE library_guard;
DEALLOCATE PREPARE library_guard;

-- 每个账号和商铺只有一条关系，删除账号或商铺时同步清理。无需保存用户坐标。
CREATE TABLE IF NOT EXISTS tb_shop_favorite (
    user_id BIGINT UNSIGNED NOT NULL,
    shop_id BIGINT UNSIGNED NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, shop_id),
    KEY idx_recent (user_id, recorded_at, shop_id),
    FOREIGN KEY (user_id) REFERENCES tb_user(id) ON DELETE CASCADE,
    FOREIGN KEY (shop_id) REFERENCES tb_shop(id) ON DELETE CASCADE
) ENGINE=InnoDB;
CREATE TABLE IF NOT EXISTS tb_shop_history (
    user_id BIGINT UNSIGNED NOT NULL,
    shop_id BIGINT UNSIGNED NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    PRIMARY KEY (user_id, shop_id),
    KEY idx_recent (user_id, recorded_at, shop_id),
    FOREIGN KEY (user_id) REFERENCES tb_user(id) ON DELETE CASCADE,
    FOREIGN KEY (shop_id) REFERENCES tb_shop(id) ON DELETE CASCADE
) ENGINE=InnoDB;
