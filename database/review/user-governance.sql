-- P35 在完成 P34 的点评库执行一次。旧令牌没有版本号，按初始版本 0 校验。
ALTER TABLE tb_user
    ADD COLUMN review_banned TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '仅限制点评身份',
    ADD COLUMN review_revision BIGINT NOT NULL DEFAULT 0 COMMENT '封禁与解封均递增';

CREATE TABLE review_user_log (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    revision BIGINT NOT NULL,
    banned TINYINT UNSIGNED NOT NULL,
    actor_id BIGINT UNSIGNED NOT NULL,
    reason VARCHAR(300) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_user_revision (user_id, revision)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 举报与可见性分开，用户提交不直接影响公开内容。保留快照供作者删除后核查。
CREATE TABLE review_report (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    kind VARCHAR(12) NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    blog_id BIGINT UNSIGNED NOT NULL,
    author_id BIGINT UNSIGNED NOT NULL,
    reporter_id BIGINT UNSIGNED NOT NULL,
    snapshot TEXT NOT NULL,
    images TEXT,
    reason VARCHAR(300) NOT NULL,
    state VARCHAR(12) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING 待处理，DISMISSED 驳回，HIDDEN 已隐藏',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    actor_id BIGINT UNSIGNED,
    decision VARCHAR(300),
    decided_at TIMESTAMP NULL,
    UNIQUE KEY uk_reporter_target (reporter_id, kind, target_id),
    INDEX idx_target (kind, target_id, state),
    INDEX idx_queue (state, id),
    INDEX idx_author (author_id, state)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
