-- 仅供已有失效表且未建立该索引的存量库执行。
ALTER TABLE cache_invalidation ADD INDEX idx_cache_lookup (cache_name, cache_key);
