package com.ease2k.life.review.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.life.review.entity.Blog;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 探店笔记数据访问接口
 */
public interface BlogMapper extends BaseMapper<Blog> {

    /**
     * 批量过滤已删除的笔记与已取关的作者，保留历史收件箱的游标位置
     * @param user 收件人 ID
     * @param ids 当前批次的笔记 ID
     * @return 仍可展示的笔记
     */
    List<Blog> visibleFeed(@Param("user") Long user, @Param("ids") List<Long> ids);
}
