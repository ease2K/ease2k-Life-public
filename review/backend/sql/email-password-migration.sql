-- 仅用于已有 email 且没有 password 列的库，不为历史用户设置默认密码。
ALTER TABLE `tb_user`
  ADD COLUMN `password` varchar(128) NULL COMMENT 'BCrypt 密码摘要，未设置时为空' AFTER `email`;
