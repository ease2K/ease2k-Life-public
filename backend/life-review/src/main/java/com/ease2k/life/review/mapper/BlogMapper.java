package com.ease2k.life.review.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.life.review.entity.Blog;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 探店笔记数据访问接口
 */
public interface BlogMapper extends BaseMapper<Blog> {

    /**
     * 命中正文时仍以数据库为准核验可见性和最新计数，避免重复传输长文本。
     * @param id 笔记编号
     * @param updated 本地正文的版本时间，未命中时为空
     * @return 隐藏或删除时为空，版本相同则省略正文
     */
    Blog visibleState(Long id, LocalDateTime updated);

    /**
     * 批量过滤已删除的笔记与已取关的作者，保留历史收件箱的游标位置
     * @param user 收件人 ID
     * @param ids 当前批次的笔记 ID
     * @return 仍可展示的笔记
     */
    List<Blog> visibleFeed(@Param("user") Long user, @Param("ids") List<Long> ids);
}
