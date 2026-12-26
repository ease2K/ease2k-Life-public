-- P38.2 Life 外卖库，完成 merchant-applications.sql 后一次性执行。申请量按提交日，审核量按状态和审核日。
ALTER TABLE life_merchant_application
    ADD INDEX idx_application_created (created_at),
    ADD INDEX idx_application_reviewed (state,reviewed_at);
