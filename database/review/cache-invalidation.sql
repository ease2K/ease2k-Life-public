-- 与商铺变更同事务写入，独立任务号防止旧回执误删后续变更。
CREATE TABLE review_cache_invalidation (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    cache_key VARCHAR(128) NOT NULL,
    token_key VARCHAR(128) NOT NULL
) ENGINE=InnoDB;
