-- P34 在已初始化的点评库执行一次。保留既有笔记和评论，作者删除的评论仍为状态 3。
ALTER TABLE tb_blog ADD COLUMN hidden TINYINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '0 展示，1 平台隐藏';

-- 变更和审核记录使用同一点评库事务，平台账号只记录编号，不跨库建立外键。
CREATE TABLE review_moderation_log (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    kind VARCHAR(12) NOT NULL,
    target_id BIGINT UNSIGNED NOT NULL,
    reviewer_id BIGINT UNSIGNED NOT NULL,
    old_status TINYINT UNSIGNED NOT NULL,
    new_status TINYINT UNSIGNED NOT NULL,
    reason VARCHAR(300) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_moderation_target (kind, target_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
