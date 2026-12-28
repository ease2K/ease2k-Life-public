-- 两个列表在等值条件后按索引逆序读取，点赞相同的笔记以主键稳定排序。
ALTER TABLE tb_blog
    ADD INDEX idx_blog_hot (hidden, liked, id),
    ADD INDEX idx_blog_user (user_id, hidden, id);
