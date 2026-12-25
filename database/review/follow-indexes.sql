-- 仅供旧版点评库停写并备份后执行一次。重复关系需人工核对，禁止自动删除。
SELECT user_id, follow_user_id, COUNT(*) AS copies
FROM tb_follow
GROUP BY user_id, follow_user_id
HAVING COUNT(*) > 1;

-- MySQL 8 InnoDB 原子执行两项变更，存在重复关系时整条 ALTER 失败，不能切换新版。
ALTER TABLE tb_follow
    ADD UNIQUE KEY uk_user_follow (user_id, follow_user_id),
    ADD KEY idx_follow_user (follow_user_id, user_id);
