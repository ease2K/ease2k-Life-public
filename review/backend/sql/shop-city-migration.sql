-- 已有库仅执行一次。新库直接使用初始化脚本。
ALTER TABLE `tb_shop`
    ADD COLUMN `city` varchar(64) NULL DEFAULT NULL COMMENT '城市名，不带末尾的市' AFTER `images`,
    ADD INDEX `idx_shop_city_type` (`city`, `type_id`);

-- 只回填 ID 和名称均符合原始示例的商户，保留其他商户及原更新时间。
UPDATE `tb_shop` SET `city` = '杭州', `update_time` = `update_time`
WHERE `city` IS NULL AND (
    (`id` = 1 AND `name` = '103茶餐厅') OR
    (`id` = 2 AND `name` = '蔡馬洪涛烤肉·老北京铜锅涮羊肉') OR
    (`id` = 3 AND `name` = '新白鹿餐厅(运河上街店)') OR
    (`id` = 4 AND `name` = 'Mamala(杭州远洋乐堤港店)') OR
    (`id` = 5 AND `name` = '海底捞火锅(水晶城购物中心店）') OR
    (`id` = 6 AND `name` = '幸福里老北京涮锅（丝联店）') OR
    (`id` = 7 AND `name` = '炉鱼(拱墅万达广场店)') OR
    (`id` = 8 AND `name` = '浅草屋寿司（运河上街店）') OR
    (`id` = 9 AND `name` = '羊老三羊蝎子牛仔排北派炭火锅(运河上街店)') OR
    (`id` = 10 AND `name` = '开乐迪KTV（运河上街店）') OR
    (`id` = 11 AND `name` = 'INLOVE KTV(水晶城店)') OR
    (`id` = 12 AND `name` = '魅(杭州远洋乐堤港店)') OR
    (`id` = 13 AND `name` = '讴K拉量贩KTV(北城天地店)') OR
    (`id` = 14 AND `name` = '星聚会KTV(拱墅区万达店)')
);
