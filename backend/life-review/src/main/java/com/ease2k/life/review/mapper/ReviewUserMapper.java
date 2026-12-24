package com.ease2k.life.review.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;
import java.util.Map;

/**
 * 在点评库内完成用户检索与邮箱脱敏。
 */
public interface ReviewUserMapper {
    /**
     * 统计笔记、未删除评论和仍处于举报状态的评论。
     * @param keyword 昵称或用户编号
     * @param banned 封禁筛选，空表示所有账号
     * @param reportedOnly 是否仅查询有待处理举报的作者
     * @param offset 跳过的用户数
     * @return 最多十一条用户摘要
     */
    List<Map<String, Object>> list(String keyword, Boolean banned, boolean reportedOnly, long offset);

    /**
     * 校验版本与原状态，防止旧页面重复操作。
     * @param id 用户编号
     * @param revision 页面读取的版本
     * @param banned 目标封禁状态
     * @return 实际更新行数
     */
    @Update("""
            UPDATE tb_user SET review_banned=#{banned},review_revision=review_revision+1
            WHERE id=#{id} AND review_revision=#{revision} AND review_banned != #{banned}
            """)
    int change(long id, long revision, boolean banned);

    /**
     * 在当前事务内记录账号处理原因。
     * @param id 用户编号
     * @param revision 新版本
     * @param banned 新状态
     * @param actor 平台账号编号
     * @param reason 处理原因
     */
    @Insert("""
            INSERT INTO review_user_log(user_id,revision,banned,actor_id,reason)
            VALUES(#{id},#{revision},#{banned},#{actor},#{reason})
            """)
    void log(long id, long revision, boolean banned, long actor, String reason);

    /**
     * 查看最近五十次账号处理。
     * @param id 用户编号
     * @return 按版本倒序排列的记录
     */
    @Select("""
            SELECT banned+0 AS banned,actor_id AS actorId,reason,DATE_FORMAT(created_at,'%Y-%m-%d %H:%i:%s') AS createdAt
            FROM review_user_log WHERE user_id=#{id} ORDER BY revision DESC LIMIT 50
            """)
    List<Map<String, Object>> history(long id);
}
