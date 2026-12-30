-- 先执行 shop-submissions.sql。独立商家与顾客分别持有申请，保留旧申请及原归属。
SET @life_guard = IF(DATABASE() IN ('ease2k_life_review','review_sale_test'), 'SELECT 1', 'ABORT_WRONG_DATABASE');
PREPARE life_guard FROM @life_guard;
EXECUTE life_guard;
DEALLOCATE PREPARE life_guard;

CREATE TABLE tb_merchant_account (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(20) CHARACTER SET ascii COLLATE ascii_general_ci NOT NULL UNIQUE,
    password_hash CHAR(60) CHARACTER SET ascii NOT NULL,
    phone CHAR(11) CHARACTER SET ascii NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB;

ALTER TABLE tb_shop_submission
    MODIFY user_id BIGINT UNSIGNED NULL,
    ADD merchant_id BIGINT NULL,
    ADD INDEX idx_merchant_submission (merchant_id,id),
    ADD CONSTRAINT fk_submission_merchant FOREIGN KEY (merchant_id) REFERENCES tb_merchant_account(id),
    ADD CONSTRAINT chk_submission_owner CHECK ((user_id IS NULL) <> (merchant_id IS NULL));
