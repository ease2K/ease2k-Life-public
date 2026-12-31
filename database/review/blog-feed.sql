-- 仅记录首次审核通过时的粉丝快照，不按今天的关注关系补投历史笔记。
CREATE TABLE IF NOT EXISTS blog_feed_outbox (
    blog_id BIGINT UNSIGNED NOT NULL COMMENT '笔记编号',
    fan_id BIGINT UNSIGNED NOT NULL COMMENT '审核时的收件人',
    score BIGINT NOT NULL COMMENT '固定的动态排序分数，毫秒',
    retry_count INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '连续失败次数',
    next_retry_time DATETIME(6) NOT NULL COMMENT '最早投递时间，UTC',
    PRIMARY KEY (blog_id, fan_id),
    KEY idx_feed_poll (next_retry_time, blog_id, fan_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='待投递的关注动态，成功后删除';
