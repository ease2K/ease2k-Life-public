package com.ease2k.life.review.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.life.review.constant.BlogMessageConstant;
import com.ease2k.life.review.dto.CommentView;
import com.ease2k.life.review.entity.Blog;
import com.ease2k.life.review.entity.BlogComments;
import com.ease2k.life.review.exception.BlogException;
import com.ease2k.life.review.exception.CommentException;
import com.ease2k.life.review.mapper.BlogCommentsMapper;
import com.ease2k.life.review.mapper.BlogMapper;
import com.ease2k.life.review.service.BlogCommentsService;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static com.ease2k.life.review.constant.CommentMessageConstant.*;

/**
 * 评论写入与笔记计数在同一事务中完成
 */
@Service
@Qualifier("reviewTransactionManager")
@RequiredArgsConstructor
public class BlogCommentsServiceImpl extends ServiceImpl<BlogCommentsMapper, BlogComments> implements BlogCommentsService {
    private static final int SIZE = 10;
    private static final int DELETED = 3;
    private static final String LIKES = "review:comment:liked:";
    private final BlogMapper blogs;
    private final StringRedisTemplate redis;

    /**
     * 查询评论或指定楼层的回复
     * @param blogId 笔记 ID
     * @param parent 根评论 ID，零表示一级列表
     * @param current 从一开始的页码
     * @param sort latest 按时间，hot 按点赞数
     * @return 当前页、是否还有下一页及全篇可见评论数
     */
    @Override
    @Transactional(transactionManager = "reviewTransactionManager", readOnly = true)
    public Map<String, Object> list(long blogId, long parent, int current, String sort) {
        if (parent < 0 || current < 1 || !List.of("latest", "hot").contains(sort)) {
            throw new CommentException(PAGE);
        }
        if (!blogs.exists(Wrappers.<Blog>lambdaQuery().eq(Blog::getId, blogId).apply("hidden=0"))) {
            throw new BlogException(BlogMessageConstant.NOT_FOUND);
        }
        var rows = baseMapper.comments(blogId, parent, "hot".equals(sort), (current - 1L) * SIZE, SIZE + 1);
        boolean more = rows.size() > SIZE;
        if (more) rows.removeLast();
        if (UserHolder.getUser() != null && !rows.isEmpty()) fillViewer(rows, UserHolder.getUser().getId());
        return Map.of("items", rows, "hasMore", more, "total", baseMapper.visibleCount(blogId));
    }

    /**
     * 一次管道查询整页的点赞状态，匿名请求不访问 Redis
     * @param rows 当前页
     * @param user 登录用户 ID
     */
    private void fillViewer(List<CommentView> rows, Long user) {
        byte[] member = user.toString().getBytes(StandardCharsets.UTF_8);
        List<Object> scores = redis.executePipelined((RedisCallback<Object>) connection -> {
            for (var row : rows) {
                row.setMine(user.equals(row.getUserId()));
                connection.zSetCommands().zScore((LIKES + row.getId()).getBytes(StandardCharsets.UTF_8), member);
            }
            return null;
        });
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).setIsLike(!rows.get(i).isDeleted() && scores.get(i) != null);
        }
    }

    /**
     * 发表评论或回复，由服务端推导根评论
     * @param blogId 笔记 ID
     * @param content 评论正文
     * @param answerId 直接回复的评论 ID，空表示一级评论
     * @return 新评论 ID
     */
    @Override
    @Transactional("reviewTransactionManager")
    public Long publish(long blogId, String content, Long answerId) {
        if (content == null || content.isBlank() || content.length() > 255) throw new CommentException(INVALID);
        lockBlog(blogId);
        long parent = 0;
        if (answerId != null) {
            BlogComments target = active(blogId, answerId);
            // 回复二级评论也归入同一楼层，不产生第三层嵌套。
            parent = target.getParentId() == 0 ? target.getId() : target.getParentId();
        }
        BlogComments row = new BlogComments().setBlogId(blogId).setUserId(UserHolder.getUser().getId())
                .setParentId(parent).setAnswerId(answerId == null ? 0 : answerId)
                .setContent(content.strip()).setStatus(0).setLiked(0);
        if (!save(row)) throw new CommentException(FAILED);
        baseMapper.setCount(blogId, baseMapper.visibleCount(blogId));
        return row.getId();
    }

    /**
     * 作者逻辑删除评论，保留其他用户的回复
     * @param blogId 笔记 ID
     * @param id 评论 ID
     */
    @Override
    @Transactional("reviewTransactionManager")
    public void removeComment(long blogId, long id) {
        lockBlog(blogId);
        var row = active(blogId, id);
        if (!row.getUserId().equals(UserHolder.getUser().getId())) throw new CommentException(FORBIDDEN);
        if (!lambdaUpdate().eq(BlogComments::getId, id).set(BlogComments::getStatus, DELETED).update()) {
            throw new CommentException(FAILED);
        }
        baseMapper.setCount(blogId, baseMapper.visibleCount(blogId));
        redis.delete(LIKES + id);
    }

    /**
     * 设置评论点赞目标状态
     * @param blogId 笔记 ID
     * @param id 评论 ID
     * @param liked 是否点赞
     * @return 最新点赞数
     */
    @Override
    @Transactional("reviewTransactionManager")
    public long like(long blogId, long id, boolean liked) {
        // 与下架操作按笔记、评论顺序加锁。
        lockBlog(blogId);
        // 同一条评论串行更新，按集合基数写回，重复提交不会累计点赞。
        var row = active(blogId, id);
        String key = LIKES + id;
        String user = UserHolder.getUser().getId().toString();
        var likes = redis.opsForZSet();
        if (liked) likes.addIfAbsent(key, user, System.currentTimeMillis());
        else likes.remove(key, user);
        long count = likes.size(key);
        if (row.getLiked() == null || row.getLiked() != count) {
            if (!lambdaUpdate().eq(BlogComments::getId, id).set(BlogComments::getLiked, count).update()) {
                throw new CommentException(FAILED);
            }
        }
        return count;
    }

    /**
     * 通过笔记行串行化同篇评论增删
     * @param blogId 笔记 ID
     * @throws BlogException 笔记不存在
     */
    private void lockBlog(long blogId) {
        if (baseMapper.lockBlog(blogId) == null) throw new BlogException(BlogMessageConstant.NOT_FOUND);
    }

    /**
     * 只允许回复、删除和点赞同篇笔记中仍正常的评论
     * @param blogId 笔记 ID
     * @param id 评论 ID
     * @return 加锁后的评论
     * @throws CommentException 评论不可用
     */
    private BlogComments active(long blogId, long id) {
        var row = baseMapper.lockComment(blogId, id);
        if (row == null) throw new CommentException(MISSING);
        return row;
    }
}
