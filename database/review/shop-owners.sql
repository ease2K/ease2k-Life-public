-- Life 商户主体使用点评用户身份。店铺归属与 Takeout 开通状态彼此独立。
SET @life_guard = IF(DATABASE() IN ('ease2k_life_review','review_sale_test'), 'SELECT 1', 'ABORT_WRONG_DATABASE');
PREPARE life_guard FROM @life_guard;
EXECUTE life_guard;
DEALLOCATE PREPARE life_guard;

CREATE TABLE tb_shop_owner (
    shop_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_shop_owner_user (user_id, shop_id),
    CONSTRAINT fk_shop_owner_shop FOREIGN KEY (shop_id) REFERENCES tb_shop(id),
    CONSTRAINT fk_shop_owner_user FOREIGN KEY (user_id) REFERENCES tb_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
