package com.ease2k.life.review.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.life.review.dto.CommentView;
import com.ease2k.life.review.entity.BlogComments;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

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
    @Select("SELECT id FROM tb_blog WHERE id=#{blogId} AND hidden=0 FOR UPDATE")
    Long lockBlog(long blogId);

    /**
     * 仅允许操作本篇正常评论，状态在 SQL 中判断以兼容 tinyint(1)
     * @param blogId 笔记 ID
     * @param id 评论 ID
     * @return 可操作的评论
     */
    BlogComments lockComment(@Param("blogId") long blogId, @Param("id") long id);

    /**
     * 统计有效明细，排除被隐藏楼层中的回复
     * @param blogId 笔记 ID
     * @return 根评论和回复的总数
     */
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
    List<CommentView> comments(@Param("blogId") long blogId, @Param("parent") long parent,
                               @Param("hot") boolean hot, @Param("offset") long offset, @Param("limit") int limit);
}
