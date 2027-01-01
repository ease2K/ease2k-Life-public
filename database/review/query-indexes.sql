-- 点评库完成治理、券交易迁移后执行一次。等值条件在前，时间或分页编号在后。
ALTER TABLE tb_voucher ADD INDEX idx_voucher_shop_status (shop_id, status);
ALTER TABLE tb_voucher_order ADD INDEX idx_voucher_order_voucher_status (voucher_id, status, id);
ALTER TABLE tb_blog_comments ADD INDEX idx_comments_user_status (user_id, status);
ALTER TABLE review_moderation_log ADD INDEX idx_moderation_created_kind (created_at, kind, new_status);
-- 举报提交与处理使用独立的统计窗口。
ALTER TABLE review_report
    ADD INDEX idx_report_created (created_at),
    ADD INDEX idx_report_decided (decided_at);
ALTER TABLE tb_blog ADD INDEX idx_blog_shop_created (shop_id, create_time);
