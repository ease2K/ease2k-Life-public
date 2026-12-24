package com.ease2k.life.review.mapper;

import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 每篇笔记只保留最新待同步版本，完成后保留版本供读请求定位榜单。
 */
public interface BlogLikeOutboxMapper {
    /**
     * 一次榜单刷新任务
     * @param blogId 笔记 ID
     * @param version 仅属于本次变更的缓存版本
     */
    record Task(long blogId, String version) {}

    /**
     * 查询已提交且退避到期的任务
     * @return 最多一百篇笔记
     */
    @Select("""
            SELECT blog_id,version FROM blog_like_outbox
            WHERE pending=1 AND next_retry_time<=UTC_TIMESTAMP(6)
            ORDER BY next_retry_time,blog_id LIMIT 100
            """)
    List<Task> pending();

    /**
     * 过期任务不能确认新版本
     * @param task 本次处理的任务
     * @return 确认成功的行数
     */
    @Update("""
            UPDATE blog_like_outbox SET pending=0,retry_count=0
            WHERE blog_id=#{blogId} AND version=#{version} AND pending=1
            """)
    int complete(Task task);

    /**
     * 失败按 1 到 60 秒退避，晚到的失败不能重启已完成的版本
     * @param task 本次处理的任务
     * @return 延迟的任务数
     */
    @Update("""
            UPDATE blog_like_outbox
            SET next_retry_time=TIMESTAMPADD(SECOND,LEAST(60,1 << LEAST(retry_count,6)),UTC_TIMESTAMP(6)),
                retry_count=retry_count+1
            WHERE blog_id=#{blogId} AND version=#{version} AND pending=1
            """)
    int retry(Task task);
}
