package com.ease2k.life.review.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import java.util.List;
import java.util.Map;

/**
 * 审核队列读取原始内容，写入时先锁定所属笔记。
 */
public interface ModerationMapper {
    /**
     * 查询指定状态的笔记或评论，多取一条判断下一页。
     * @param comments 是否查询评论
     * @param state 内容状态，负数表示全部
     * @param keyword 正文、标题或编号
     * @param offset 跳过条数
     * @return 审核明细
     */
    List<Map<String, Object>> queue(boolean comments, int state, String keyword, long offset);

    /**
     * 分页读取商户申请快照，保留分类已经删除的申请。
     * @param state 申请状态，负数表示全部
     * @param keyword 店名、地址或申请编号
     * @param offset 跳过条数
     * @return 最多十一条申请
     */
    List<Map<String, Object>> shops(int state, String keyword, long offset);

    /**
     * 查询审核轨迹。
     * @param kind 内容类型
     * @param id 内容编号
     * @return 最近的审核记录
     */
    @Select("""
            SELECT reviewer_id AS reviewerId, old_status AS oldStatus, new_status AS newStatus,
                   reason, DATE_FORMAT(created_at,'%Y-%m-%d %H:%i:%s') AS createdAt
            FROM review_moderation_log WHERE kind=#{kind} AND target_id=#{id} ORDER BY id DESC LIMIT 50
            """)
    List<Map<String, Object>> history(String kind, long id);

    /**
     * 锁定笔记，允许平台恢复隐藏笔记。
     * @param blog 笔记编号
     * @return 当前可见性
     */
    @Select("SELECT hidden FROM tb_blog WHERE id=#{blog} FOR UPDATE")
    Integer lock(long blog);

    /**
     * 只更新当前状态仍一致的笔记。
     * @param id 笔记编号
     * @param old 原状态
     * @param next 目标状态
     * @return 变更行数
     */
    @Update("UPDATE tb_blog SET hidden=#{next} WHERE id=#{id} AND hidden=#{old}")
    int blog(long id, int old, int next);

    /**
     * 绑定所属笔记和原状态，禁止跨篇审核。
     * @param blog 笔记编号
     * @param id 评论编号
     * @param old 原状态
     * @param next 目标状态
     * @return 变更行数
     */
    @Update("UPDATE tb_blog_comments SET status=#{next} WHERE blog_id=#{blog} AND id=#{id} AND status=#{old}")
    int comment(long blog, long id, int old, int next);

    /**
     * 记录实际执行变更的平台账号。
     * @param kind 内容类型
     * @param id 内容编号
     * @param actor 审核人
     * @param old 原状态
     * @param next 目标状态
     * @param reason 审核理由
     */
    @Insert("""
            INSERT INTO review_moderation_log(kind,target_id,reviewer_id,old_status,new_status,reason)
            VALUES(#{kind},#{id},#{actor},#{old},#{next},#{reason})
            """)
    void log(String kind, long id, long actor, int old, int next, String reason);
}
