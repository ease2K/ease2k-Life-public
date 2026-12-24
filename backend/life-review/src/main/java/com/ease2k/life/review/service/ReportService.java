package com.ease2k.life.review.service;

import com.ease2k.life.review.constant.ModerationMessageConstant;
import com.ease2k.life.review.exception.ModerationException;
import com.ease2k.life.review.exception.ReportException;
import com.ease2k.life.review.mapper.BlogCommentsMapper;
import com.ease2k.life.review.mapper.BlogMapper;
import com.ease2k.life.review.mapper.ModerationMapper;
import com.ease2k.life.review.mapper.ReportMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Set;

import static com.ease2k.life.review.constant.ReportMessageConstant.*;

/**
 * 受理用户举报，平台处理时复用内容审核的锁、计数和审计。
 */
@Service
@RequiredArgsConstructor
public class ReportService {
    private final ReportMapper reports;
    private final ModerationService moderation;
    private final ModerationMapper locks;
    private final BlogMapper blogs;
    private final BlogCommentsMapper comments;

    /**
     * 仅受理当前公开可见的他人内容。
     * @param blog 笔记编号
     * @param comment 评论编号，举报笔记时为空
     * @param reporter 举报人
     * @param reason 举报原因
     * @throws ReportException 内容不可用、自报、重复或理由无效
     */
    @Transactional("reviewTransactionManager")
    public void submit(long blog, Long comment, long reporter, String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 300) throw new ReportException(INVALID);
        if (comments.lockBlog(blog) == null) throw new ReportException(UNAVAILABLE);
        long author;
        String snapshot;
        String images = null;
        if (comment == null) {
            var note = blogs.selectById(blog);
            author = note.getUserId();
            images = note.getImages();
            snapshot = note.getTitle() + "\n" + note.getContent();
        } else {
            var reply = comments.lockComment(blog, comment);
            if (reply == null) throw new ReportException(UNAVAILABLE);
            author = reply.getUserId();
            snapshot = reply.getContent();
        }
        if (author == reporter) throw new ReportException(SELF);
        try {
            reports.submit(comment == null ? "blogs" : "comments", comment == null ? blog : comment,
                    blog, author, reporter, snapshot, images, reason.strip());
        } catch (DuplicateKeyException duplicate) {
            throw new ReportException(DUPLICATE);
        }
    }

    /**
     * 查询举报及处理历史。
     * @param state 状态
     * @param author 作者编号，零表示全部
     * @param page 页号
     * @return 举报列表及下一页标记
     * @throws ModerationException 筛选条件无效
     */
    public Map<String, Object> queue(String state, long author, int page) {
        if (page < 1 || author < 0 || !Set.of("PENDING", "DISMISSED", "HIDDEN").contains(state)) {
            throw new ModerationException(ModerationMessageConstant.INVALID);
        }
        var rows = reports.queue(state, author, (page - 1L) * 10);
        return Map.of("items", rows.stream().limit(10).toList(), "hasMore", rows.size() > 10);
    }

    /**
     * 处理举报时只允许驳回或隐藏，不通过举报恢复内容。
     * @param id 举报编号
     * @param actor 平台处理人
     * @param hide 是否隐藏
     * @param reason 处理理由
     * @throws ModerationException 理由无效或目标状态已变化
     */
    @Transactional("reviewTransactionManager")
    public void decide(long id, long actor, Boolean hide, String reason) {
        if (hide == null || reason == null || reason.isBlank() || reason.length() > 300) {
            throw new ModerationException(ModerationMessageConstant.REASON);
        }
        if (!hide) {
            if (reports.dismiss(id, actor, reason.strip()) == 0) throw new ModerationException(ModerationMessageConstant.STALE);
            return;
        }
        var target = reports.find(id);
        // 先锁笔记，再核对举报状态，和常规审核入口保持相同的锁顺序。
        if (target == null || locks.lock(target.blog()) == null || reports.pending(id) == null) {
            throw new ModerationException(ModerationMessageConstant.STALE);
        }
        Integer state = "comments".equals(target.kind()) ? reports.commentState(target.target()) : Integer.valueOf(0);
        if (state == null || state > 1) throw new ModerationException(ModerationMessageConstant.STALE);
        moderation.decide(target.kind(), target.target(), actor,
                new ModerationService.Decision(target.blog(), state, true, reason));
    }
}
