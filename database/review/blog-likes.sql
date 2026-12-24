-- 达人探店点赞明细与可靠同步事件。历史点赞总数保留，无法推断的历史用户不补造明细。
CREATE TABLE IF NOT EXISTS tb_blog_like (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    blog_id BIGINT UNSIGNED NOT NULL COMMENT '笔记 ID',
    user_id BIGINT UNSIGNED NOT NULL COMMENT '点赞用户 ID',
    create_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '首次有效点赞时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_blog_user (blog_id, user_id),
    KEY idx_blog_time (blog_id, create_time, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='探店笔记点赞明细';

-- 同一笔记只需同步最新榜单，版本随每次有效变更替换，旧任务不能确认新版本。
CREATE TABLE IF NOT EXISTS blog_like_outbox (
    blog_id BIGINT UNSIGNED NOT NULL PRIMARY KEY COMMENT '笔记 ID',
    version CHAR(36) NOT NULL COMMENT '本次榜单版本',
    pending TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '1 待同步，0 已完成',
    retry_count INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '连续失败次数',
    next_retry_time DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '下次同步时间',
    KEY idx_outbox_poll (pending, next_retry_time, blog_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='探店点赞榜同步任务';
