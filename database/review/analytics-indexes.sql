-- P38.2 点评库，完成 voucher-trade.sql 后一次性执行。按事件时间筛选，活跃用户去重直接读取作者编号。
ALTER TABLE tb_user ADD INDEX idx_user_created (create_time);
ALTER TABLE tb_blog ADD INDEX idx_blog_created_user (create_time,user_id);
-- 最新评论按楼层倒序读取，末列覆盖可见数与楼层回复数统计。
ALTER TABLE tb_blog_comments
    ADD INDEX idx_comments_created_user (create_time,user_id),
    ADD INDEX idx_comments_thread (blog_id,parent_id,create_time,id,status);
ALTER TABLE tb_blog_like ADD INDEX idx_like_created (create_time);
ALTER TABLE tb_follow ADD INDEX idx_follow_created (create_time);

-- 下单转化需要区分旧单和已支付订单，流水按动作和事件时间查询。
ALTER TABLE tb_voucher_order ADD INDEX idx_voucher_created_pay (create_time,pay_deadline,pay_time);
ALTER TABLE tb_voucher_order_log ADD INDEX idx_trade_action_time (action,create_time,order_id,amount);
