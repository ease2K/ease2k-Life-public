package com.ease2k.review.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.review.dto.CommentView;
import com.ease2k.review.entity.BlogComments;
import org.apache.ibatis.annotations.*;

import java.util.List;

/**
 * 评论和回复共用一张表，根评论的 parent_id 为零
 */
public interface BlogCommentsMapper extends BaseMapper<BlogComments> {
    /**
     * 同篇笔记的发布和删除先锁笔记，避免删除与追加回复交错
     * @param blogId 笔记 ID
     * @return 已锁定的笔记 ID
     */
    @Select("SELECT id FROM tb_blog WHERE id=#{blogId} FOR UPDATE")
    Long lockBlog(long blogId);

    /**
     * 仅允许操作本篇正常评论，状态在 SQL 中判断以兼容 tinyint(1)
     * @param blogId 笔记 ID
     * @param id 评论 ID
     * @return 可操作的评论
     */
    @Select("""
            SELECT c.* FROM tb_blog_comments c
            WHERE c.blog_id=#{blogId} AND c.id=#{id} AND c.status=0
            AND (c.parent_id=0 OR EXISTS (SELECT 1 FROM tb_blog_comments p
                WHERE p.id=c.parent_id AND p.parent_id=0 AND p.blog_id=c.blog_id AND p.status IN (0,3)))
            FOR UPDATE
            """)
    BlogComments lockComment(@Param("blogId") long blogId, @Param("id") long id);

    /**
     * 统计有效明细，排除被隐藏楼层中的回复
     * @param blogId 笔记 ID
     * @return 根评论和回复的总数
     */
    @Select("""
            SELECT COUNT(*) FROM tb_blog_comments c
            LEFT JOIN tb_blog_comments p ON p.id=c.parent_id AND p.blog_id=c.blog_id
            WHERE c.blog_id=#{blogId} AND c.status=0 AND (c.parent_id=0 OR (p.parent_id=0 AND p.status IN (0,3)))
            """)
    int visibleCount(long blogId);

    /**
     * 用可见明细校正历史空值和示例库中缺少明细的旧计数
     * @param blogId 笔记 ID
     * @param count 可见评论总数
     */
    @Update("UPDATE tb_blog SET comments=#{count} WHERE id=#{blogId}")
    void setCount(@Param("blogId") long blogId, @Param("count") int count);

    /**
     * 分页查询作者和回复对象，已删除根评论仅在仍有正常回复时占位
     * @param blogId 笔记 ID
     * @param parent 根评论 ID，零表示一级列表
     * @param hot 是否按热度排序
     * @param offset 跳过的记录数
     * @param limit 包括下一页探测行的查询上限
     * @return 评论及公开作者信息
     */
    @Select("""
            <script>
            SELECT c.id,c.parent_id,c.answer_id,c.create_time,c.status=3 AS deleted,
                   IF(c.status=0,c.content,NULL) AS content, IF(c.status=0,c.user_id,NULL) AS user_id,
                   u.nick_name AS name, au.nick_name AS answer_name,
                   IF(c.status=0,COALESCE(c.liked,0),0) AS liked, COALESCE(r.n,0) AS replies
            FROM tb_blog_comments c
            LEFT JOIN tb_user u ON u.id=c.user_id AND c.status=0
            LEFT JOIN tb_blog_comments a ON a.id=c.answer_id AND a.blog_id=c.blog_id AND a.status=0
            LEFT JOIN tb_user au ON au.id=a.user_id
            LEFT JOIN tb_blog_comments p ON p.id=c.parent_id AND p.blog_id=c.blog_id AND p.parent_id=0
            LEFT JOIN (SELECT parent_id,COUNT(*) n FROM tb_blog_comments
                       WHERE blog_id=#{blogId} AND status=0 AND parent_id>0 GROUP BY parent_id) r
                       ON r.parent_id=c.id
            WHERE c.blog_id=#{blogId} AND c.parent_id=#{parent}
              AND ((#{parent}=0 AND (c.status=0 OR (c.status=3 AND r.n>0)))
                   OR (#{parent}>0 AND p.status IN (0,3) AND c.status=0))
            ORDER BY <if test="hot">liked DESC,</if> c.create_time DESC,c.id DESC
            LIMIT #{offset},#{limit}
            </script>
            """)
    List<CommentView> comments(@Param("blogId") long blogId, @Param("parent") long parent,
                               @Param("hot") boolean hot, @Param("offset") long offset, @Param("limit") int limit);
}
