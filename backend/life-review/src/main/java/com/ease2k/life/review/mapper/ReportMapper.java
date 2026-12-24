package com.ease2k.life.review.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/**
 * 举报单只保存点评内容快照和双方编号，不依赖跨库账号关联。
 */
public interface ReportMapper {
    /**
     * 同一用户对同一内容只允许提交一次。
     * @param kind 内容类型
     * @param target 目标编号
     * @param blog 笔记编号
     * @param author 作者编号
     * @param reporter 举报人编号
     * @param snapshot 原文快照
     * @param images 笔记图片地址，评论为空
     * @param reason 举报理由
     */
    @Insert("""
            INSERT INTO review_report(kind,target_id,blog_id,author_id,reporter_id,snapshot,images,reason)
            VALUES(#{kind},#{target},#{blog},#{author},#{reporter},#{snapshot},#{images},#{reason})
            """)
    void submit(String kind, long target, long blog, long author, long reporter,
                String snapshot, String images, String reason);

    /**
     * 按状态和作者分页查询。
     * @param state 处理状态
     * @param author 作者编号，零表示全部
     * @param offset 跳过条数
     * @return 最多十一条举报
     */
    List<Map<String, Object>> queue(String state, long author, long offset);

    /**
     * 读取稳定的目标编号，最终决定以加锁后的状态为准。
     * @param id 举报编号
     * @return 目标信息
     */
    @Select("SELECT kind,target_id AS target,blog_id AS blog FROM review_report WHERE id=#{id} AND state='PENDING'")
    Target find(long id);

    /**
     * 举报指向的原始内容。
     * @param kind 内容类型
     * @param target 目标编号
     * @param blog 所属笔记
     */
    record Target(String kind, long target, long blog) {}

    /**
     * 取得笔记锁后检查举报是否仍待处理。
     * @param id 举报编号
     * @return 存在时返回编号
     */
    @Select("SELECT id FROM review_report WHERE id=#{id} AND state='PENDING' FOR UPDATE")
    Long pending(long id);

    /**
     * 查询评论当前状态，已删除时不允许隐藏。
     * @param id 评论编号
     * @return 评论状态
     */
    @Select("SELECT status+0 FROM tb_blog_comments WHERE id=#{id} FOR UPDATE")
    Integer commentState(long id);

    /**
     * 驳回只处理当前举报，保留其他举报人的独立理由。
     * @param id 举报编号
     * @param actor 处理人
     * @param reason 驳回原因
     * @return 更新行数
     */
    @Update("""
            UPDATE review_report SET state='DISMISSED',actor_id=#{actor},decision=#{reason},decided_at=NOW()
            WHERE id=#{id} AND state='PENDING'
            """)
    int dismiss(long id, long actor, String reason);

    /**
     * 同一目标被隐藏后，关联的待处理举报统一结案。
     * @param kind 内容类型
     * @param target 目标编号
     * @param actor 审核人
     * @param reason 处理原因
     */
    @Update("""
            UPDATE review_report SET state='HIDDEN',actor_id=#{actor},decision=#{reason},decided_at=NOW()
            WHERE kind=#{kind} AND target_id=#{target} AND state='PENDING'
            """)
    void close(String kind, long target, long actor, String reason);
}
