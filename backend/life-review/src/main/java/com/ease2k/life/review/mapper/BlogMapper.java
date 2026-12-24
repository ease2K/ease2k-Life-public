package com.ease2k.life.review.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.life.review.entity.Blog;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 探店笔记数据访问接口
 */
public interface BlogMapper extends BaseMapper<Blog> {

    /**
     * 串行处理同篇笔记的点赞变更，历史空计数按零处理
     * @param id 笔记 ID
     * @return 当前点赞数，笔记不存在时返回 null
     */
    @Select("SELECT COALESCE(liked, 0) FROM tb_blog WHERE id = #{id} AND hidden=0 FOR UPDATE")
    Integer lockLikes(Long id);

    /**
     * 批量过滤已删除的笔记与已取关的作者，保留历史收件箱的游标位置
     * @param user 收件人 ID
     * @param ids 当前批次的笔记 ID
     * @return 仍可展示的笔记
     */
    List<Blog> visibleFeed(@Param("user") Long user, @Param("ids") List<Long> ids);
}
