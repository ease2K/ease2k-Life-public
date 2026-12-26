-- 仅在 analytics_load.sql 造数后执行。半数同一账号在两库交易，另有外卖独有账号和未绑定访客。
SET @life_shop=25;
INSERT INTO p3_test.user(id,openid)
SELECT id,CASE MOD(id,4) WHEN 0 THEN CONCAT('guest-',id) WHEN 1 THEN CONCAT('life:',id+1000000)
       ELSE CONCAT('life:',id) END FROM tb_voucher_order WHERE id BETWEEN 1000001 AND 1100000;
-- 每位顾客一单，每五人追加一笔相同时间的重复订单，验证去重。
INSERT INTO p3_test.life_orders(number,status,user_id,address_book_id,order_time,amount)
SELECT CONCAT('load-',id),5,id,1,create_time,10 FROM tb_voucher_order WHERE id BETWEEN 1000001 AND 1100000
UNION ALL
SELECT CONCAT('again-',id),5,id,1,create_time,10 FROM tb_voucher_order WHERE id BETWEEN 1000001 AND 1100000 AND MOD(id,5)=0;
ANALYZE TABLE p3_test.user,p3_test.life_orders;
