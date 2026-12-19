-- 仅用于未增加邮箱列的旧库，新初始化的库无需重复执行。
-- 邮箱验证码登录支持邮箱独立注册，手机号字段因此允许为空。
ALTER TABLE `tb_user`
  ROW_FORMAT = DYNAMIC,
  MODIFY COLUMN `phone` varchar(11) NULL COMMENT '手机号码',
  ADD COLUMN `email` varchar(255) NULL COMMENT '邮箱地址' AFTER `phone`,
  ADD UNIQUE INDEX `uk_user_email` (`email`);
