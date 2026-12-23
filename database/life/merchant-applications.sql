-- 仅用于已安装平台账号与审计表的 Life 外卖库，点评库保持只读。
SET @life_guard = IF(DATABASE() IN ('ease2k_life_takeout','p3_test')
    AND EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='life_audit'),
    'SELECT 1', 'ABORT_WRONG_DATABASE');
PREPARE life_guard FROM @life_guard;
EXECUTE life_guard;
DEALLOCATE PREPARE life_guard;

-- 同一申请人每店仅一笔待审，不能由首位申请者占住整家商铺。历史记录不保存密码。
CREATE TABLE life_merchant_application (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    shop_id BIGINT NOT NULL, applicant_id BIGINT NOT NULL,
    shop_name VARCHAR(128) NOT NULL, address VARCHAR(255) NOT NULL,
    contact VARCHAR(40) NOT NULL, phone VARCHAR(11) NOT NULL, statement VARCHAR(300) NOT NULL,
    state ENUM('PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING',
    created_at DATETIME(3) NOT NULL, reviewed_at DATETIME(3), reviewer_id BIGINT,
    note VARCHAR(300), username VARCHAR(20),
    pending_shop BIGINT GENERATED ALWAYS AS (IF(state='PENDING',shop_id,NULL)) STORED,
    UNIQUE KEY uk_applicant_pending (applicant_id,pending_shop),
    INDEX idx_application_mine (applicant_id,shop_id,id),
    INDEX idx_application_queue (state,id),
    INDEX idx_application_shop (shop_id,state)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
