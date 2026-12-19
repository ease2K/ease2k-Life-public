-- 若存在历史重复订单，建索引会失败，需人工核对，保留全部原始记录。
SELECT user_id, voucher_id, COUNT(*) AS copies FROM tb_voucher_order
GROUP BY user_id, voucher_id HAVING COUNT(*) > 1;

-- 联合唯一索引限制每人每券一单，另一个索引支持按用户倒序查询订单。
ALTER TABLE tb_voucher_order
    ADD UNIQUE KEY uk_user_voucher (user_id, voucher_id),
    ADD KEY idx_user_order (user_id, id);
