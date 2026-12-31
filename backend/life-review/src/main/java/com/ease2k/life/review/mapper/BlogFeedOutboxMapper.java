package com.ease2k.life.review.mapper;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 关注动态的待投递明细，仅首次通过审核时生成。
 */
public interface BlogFeedOutboxMapper {
    /**
     * 每个收件人独立重试，同篇笔记的所有收件人共用分数。
     * @param blogId 笔记编号
     * @param fanId 审核时的粉丝编号
     * @param score 首次审核通过时的毫秒时间戳
     * @param retryCount 读取时的失败次数，防止并发失败重复退避
     */
    record Task(long blogId, long fanId, long score, int retryCount) {}

    /**
     * 与审核结果一并提交粉丝快照，不为之后新增的关注关系补投。
     * @param blogId 笔记编号
     * @param score 审核时间，单位毫秒
     */
    void enqueue(@Param("blogId") long blogId, @Param("score") long score);

    /**
     * 按到期时间和主键稳定排序，限制每批 Redis 流水线大小。
     * @return 至多 256 条待投递明细
     */
    @Select("""
            SELECT blog_id AS blogId, fan_id AS fanId, score, retry_count AS retryCount
            FROM blog_feed_outbox WHERE next_retry_time <= UTC_TIMESTAMP(6)
            ORDER BY next_retry_time, blog_id, fan_id LIMIT 256
            """)
    List<Task> pending();

    /**
     * 仅删除已经成功写入收件箱的任务。
     * @param batch 成功批次
     */
    void complete(@Param("batch") List<Task> batch);

    /**
     * 对仍处于本轮尝试的任务执行退避，已成功的任务不会重建。
     * @param batch 失败批次
     */
    void retry(@Param("batch") List<Task> batch);
}
