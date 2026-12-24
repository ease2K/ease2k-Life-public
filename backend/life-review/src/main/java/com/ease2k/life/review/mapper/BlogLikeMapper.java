package com.ease2k.life.review.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 点赞关系、计数和同步任务共用点评事务。
 */
public interface BlogLikeMapper {
    /**
     * 唯一键冲突时保留首次点赞时间
     * @param blog 笔记 ID
     * @param user 用户 ID
     * @return 新增为 1，已存在为 0
     */
    @Insert("INSERT IGNORE INTO tb_blog_like(blog_id,user_id,create_time) VALUES(#{blog},#{user},UTC_TIMESTAMP(6))")
    int add(@Param("blog") long blog, @Param("user") long user);

    /**
     * 仅旧接口以替换行数判断切换前的状态，冲突时直接取得排他锁。
     * @param blog 笔记 ID
     * @param user 用户 ID
     * @return 新增为 1，替换原关系为 2
     */
    @Insert("REPLACE INTO tb_blog_like(blog_id,user_id,create_time) VALUES(#{blog},#{user},UTC_TIMESTAMP(6))")
    int toggleRelation(@Param("blog") long blog, @Param("user") long user);

    /**
     * 取消有效点赞
     * @param blog 笔记 ID
     * @param user 用户 ID
     * @return 实际删除数
     */
    @Delete("DELETE FROM tb_blog_like WHERE blog_id=#{blog} AND user_id=#{user}")
    int remove(@Param("blog") long blog, @Param("user") long user);

    /**
     * 只对公开笔记原子增减，保留无明细的历史基数
     * @param blog 笔记 ID
     * @param delta 增加一或减少一
     * @return 实际更新数
     */
    @Update("""
            UPDATE tb_blog SET liked=CAST(COALESCE(liked,0) AS SIGNED)+#{delta}
            WHERE id=#{blog} AND hidden=0 AND (#{delta}=1 OR liked>0)
            """)
    int adjust(@Param("blog") long blog, @Param("delta") int delta);

    /**
     * 查询当前可见计数
     * @param blog 笔记 ID
     * @return 隐藏或不存在时返回空
     */
    @Select("SELECT COALESCE(liked,0) FROM tb_blog WHERE id=#{blog} AND hidden=0")
    Integer count(long blog);

    /**
     * 合并同一笔记的待同步任务，新变更不继承失败退避
     * @param blog 笔记 ID
     * @param version 本次变更的唯一版本
     */
    @Insert("""
            INSERT INTO blog_like_outbox(blog_id,version,next_retry_time) VALUES(#{blog},#{version},UTC_TIMESTAMP(6))
            ON DUPLICATE KEY UPDATE version=#{version},pending=1,retry_count=0,next_retry_time=UTC_TIMESTAMP(6)
            """)
    void enqueue(@Param("blog") long blog, @Param("version") String version);

    /**
     * 整页查询本人的点赞关系
     * @param blogIds 笔记 ID 列表
     * @param userId 用户 ID
     * @return 已点赞笔记 ID
     */
    List<Long> likedBlogIds(@Param("blogIds") List<Long> blogIds, @Param("userId") long userId);

    /**
     * 在同一查询中校验可见性与榜单版本
     * @param blog 笔记 ID
     * @return 隐藏或缺失返回 null，尚无任务返回空串
     */
    String visibleVersion(@Param("blog") long blog);

    /**
     * 以明细主键打破微秒同分
     * @param blog 笔记 ID
     * @return 最早仍保留点赞的五位用户
     */
    @Select("SELECT user_id FROM tb_blog_like WHERE blog_id=#{blog} ORDER BY create_time,id LIMIT 5")
    List<Long> firstUserIds(long blog);
}
