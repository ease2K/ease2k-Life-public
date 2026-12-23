package com.ease2k.life.review.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.ease2k.life.review.entity.BlogComments;
import java.util.Map;

/**
 * 笔记评论服务
 */
public interface BlogCommentsService extends IService<BlogComments> {

    /**
     * 查询评论或指定楼层的回复
     * @param blogId 笔记 ID
     * @param parent 根评论 ID，零表示一级列表
     * @param current 从一开始的页码
     * @param sort latest 按时间，hot 按点赞数
     * @return 当前页、是否还有下一页及全篇可见评论数
     */
    Map<String, Object> list(long blogId, long parent, int current, String sort);

    /**
     * 发表评论或回复，由服务端推导根评论
     * @param blogId 笔记 ID
     * @param content 评论正文
     * @param answerId 直接回复的评论 ID，空表示一级评论
     * @return 新评论 ID
     */
    Long publish(long blogId, String content, Long answerId);

    /**
     * 作者逻辑删除评论，保留其他用户的回复
     * @param blogId 笔记 ID
     * @param id 评论 ID
     */
    void removeComment(long blogId, long id);

    /**
     * 设置评论点赞目标状态
     * @param blogId 笔记 ID
     * @param id 评论 ID
     * @param liked 是否点赞
     * @return 最新点赞数
     */
    long like(long blogId, long id, boolean liked);
}
