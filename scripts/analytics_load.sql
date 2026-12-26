-- 仅由 check_monolith 在一次性双库执行。固定 365 天分布，避免每轮随机样本漂移。
CREATE TEMPORARY TABLE sample (n INT PRIMARY KEY, ts DATETIME);
SET SESSION cte_max_recursion_depth=100001;
INSERT INTO sample WITH RECURSIVE seq(n) AS (
    SELECT 1 UNION ALL SELECT n+1 FROM seq WHERE n<100000
) SELECT n, CURDATE() - INTERVAL (1+MOD(n*7919,31536000)) SECOND FROM seq;
INSERT INTO tb_user(id,email,create_time)
SELECT 1000000+n,CONCAT(n,'@example.invalid'),ts FROM sample;
INSERT INTO tb_blog(id,shop_id,user_id,title,images,content,create_time)
SELECT 1000000+n,1,1000000+n,'压测','',REPEAT('x',256),ts FROM sample;
-- 每十条中两条属于热门笔记，包含一级评论及回复。
INSERT INTO tb_blog_comments(id,user_id,blog_id,parent_id,answer_id,status,liked,content,create_time)
SELECT 1000000+n,1000000+n,IF(n%10 IN (1,2),1000001,1000000+n),
       IF(n%10=2,999999+n,0),IF(n%10=2,999999+n,0),0,0,REPEAT('c',80),ts FROM sample;
INSERT INTO tb_blog_like(blog_id,user_id,create_time)
SELECT 1000001,1000000+n,ts FROM sample;
INSERT INTO tb_follow(user_id,follow_user_id,create_time)
SELECT 1000000+n,1,ts FROM sample;
INSERT INTO tb_voucher_order(id,user_id,voucher_id,status,create_time,pay_deadline,pay_time,use_time)
SELECT 1000000+n,1000000+n,1,IF(n%2,2,3),ts,ts+INTERVAL 15 MINUTE,ts,IF(n%2,NULL,ts) FROM sample;
INSERT INTO tb_voucher_order_log(order_id,action,before_status,after_status,operator_type,amount,request_id,create_time)
SELECT 1000000+n,'PAY',1,2,'USER',100,CONCAT('p',n),ts FROM sample;
INSERT INTO tb_voucher_order_log(order_id,action,before_status,after_status,operator_type,amount,request_id,create_time)
SELECT 1000000+n,'VERIFY',2,3,'SHOP',100,CONCAT('v',n),ts FROM sample WHERE n%2=0;
INSERT INTO p3_test.life_merchant_application(shop_id,applicant_id,shop_name,address,contact,phone,statement,state,created_at,reviewed_at)
SELECT n,n,'压测','','','','',IF(n%4,'APPROVED','REJECTED'),ts,ts FROM sample;
ANALYZE TABLE tb_user,tb_blog,tb_blog_comments,tb_blog_like,tb_follow,tb_voucher_order,
              tb_voucher_order_log,p3_test.life_merchant_application;
