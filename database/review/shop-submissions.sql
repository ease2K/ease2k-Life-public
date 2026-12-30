-- 先执行 shop-owners.sql。申请编号与通过后分配的公开商铺编号独立。
CREATE TABLE tb_shop_submission (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    name VARCHAR(128) NOT NULL,
    type_id BIGINT UNSIGNED NOT NULL,
    images VARCHAR(1024) NOT NULL,
    city VARCHAR(64) NOT NULL,
    area VARCHAR(128) NOT NULL,
    address VARCHAR(255) NOT NULL,
    x DOUBLE NOT NULL,
    y DOUBLE NOT NULL,
    avg_price BIGINT,
    open_hours VARCHAR(32) NOT NULL,
    state TINYINT UNSIGNED NOT NULL DEFAULT 2 COMMENT '0 已通过，2 待审核，3 已驳回',
    shop_id BIGINT UNSIGNED UNIQUE,
    reason VARCHAR(300),
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_submission_queue (state, id),
    INDEX idx_submission_mine (user_id, state, id),
    FOREIGN KEY (user_id) REFERENCES tb_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;
