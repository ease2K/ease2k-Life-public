-- 仅在开发库执行。没有提供 BCrypt 哈希时保留禁用账号。
SET NAMES utf8mb4;
SET @life_shop=2;
START TRANSACTION;
INSERT INTO life_merchant VALUES(2,'早安三镇·热干面','江汉区前进五路 28 号',1);
INSERT INTO employee(username,name,password,phone,sex,id_number,status,permission_mask)
VALUES('shop2','早安三镇店长',COALESCE(@shop2_hash,''),'00000000000','0','000000000000000000',IF(LENGTH(@shop2_hash)=60,1,0),95);
INSERT INTO category(type,name,sort,status) VALUES(1,'单品',1,1);
SET @noodles=LAST_INSERT_ID();
INSERT INTO dish(category_id,name,price,status) VALUES(@noodles,'招牌热干面',6.00,1),(@noodles,'鲜豆浆',3.00,1);
UPDATE life_stock SET available=10 WHERE merchant_id=2;
COMMIT;
SET @life_shop=NULL;
