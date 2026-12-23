-- 已有多商户外卖库在停写并备份后执行一次。先完成 coupons.sql，禁止在原外卖库执行。
SET @life_guard = IF(DATABASE() IN ('ease2k_life_takeout','p3_test')
    AND EXISTS(SELECT 1 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='life_coupon_claim'),
    'SELECT 1', 'ABORT_WRONG_DATABASE');
PREPARE life_guard FROM @life_guard;
EXECUTE life_guard;
DEALLOCATE PREPARE life_guard;
SET NAMES utf8mb4;

-- 老活动沿用原有效期和不限量规则。暂停及停止发放均不影响已领券的使用。
ALTER TABLE life_coupon
    ADD COLUMN title VARCHAR(40) NOT NULL DEFAULT '外卖满减券',
    ADD COLUMN issue_state ENUM('DRAFT','PUBLISHED','PAUSED','STOPPED') NOT NULL DEFAULT 'PUBLISHED',
    ADD COLUMN quantity INT NULL,
    ADD COLUMN budget BIGINT NULL,
    ADD COLUMN claimed BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_campaign_limit CHECK (claimed >= 0 AND (quantity IS NULL OR (quantity > 0 AND claimed <= quantity))
        AND (budget IS NULL OR (budget >= discount AND claimed <= budget DIV discount))),
    ADD INDEX idx_campaign_shop (merchant_id,id);

-- 一人一券，退券后仍保留给原领取人。所有状态都占用发放名额。
UPDATE life_coupon c
LEFT JOIN (SELECT coupon_id, COUNT(*) AS issued FROM life_coupon_claim GROUP BY coupon_id) a ON a.coupon_id=c.id
SET c.claimed=COALESCE(a.issued,0);
