package com.ease2k.life.review.service;

import com.ease2k.life.review.exception.ModerationException;
import com.ease2k.life.review.mapper.BlogCommentsMapper;
import com.ease2k.life.review.mapper.ModerationMapper;
import com.ease2k.life.review.mapper.ReportMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

import static com.ease2k.life.review.constant.ModerationMessageConstant.*;

/**
 * 笔记先审后发，笔记隐藏不改变各楼层独立的审核结果。
 */
@Service
@RequiredArgsConstructor
public class ModerationService {
    private final com.ease2k.life.merchant.MerchantLifeShopService shops;
    private final BlogService blogs;
    private final ModerationMapper mapper;
    private final ReportMapper reports;
    private final BlogCommentsMapper comments;

    /**
     * 评论状态 1 为举报，2 为隐藏，3 为作者删除且不可恢复。
     * @param blogId 所属笔记，店铺申请无需填写
     * @param state 操作前状态
     * @param hide 是否隐藏
     * @param reason 审核理由
     */
    public record Decision(Long blogId, Integer state, Boolean hide, String reason) {}

    /**
     * 确认目标类型并排除不可管理的状态。
     * @param kind 笔记或评论
     * @param state 状态，查询全部时为负一
     * @return 是否为评论
     * @throws ModerationException 类型或状态不合法
     */
    private boolean isComment(String kind, int state) {
        boolean comment = "comments".equals(kind);
        if ((!comment && !"blogs".equals(kind)) || state < -1 || state > (comment ? 2 : 3)) {
            throw new ModerationException(INVALID);
        }
        return comment;
    }

    /**
     * 按内容类型和自身状态检索。
     * @param kind 内容类型
     * @param state 状态
     * @param keyword 搜索词
     * @param page 页号
     * @return 当前页及下一页标志
     * @throws ModerationException 查询条件不合法
     */
    public Map<String, Object> queue(String kind, int state, String keyword, int page) {
        if (page < 1 || keyword.length() > 128) throw new ModerationException(INVALID);
        boolean shop = "shops".equals(kind);
        if (shop && state != -1 && state != 0 && state != 2 && state != 3) throw new ModerationException(INVALID);
        long offset = (page - 1L) * 10;
        var rows = shop ? mapper.shops(state, keyword.strip(), offset)
                : mapper.queue(isComment(kind, state), state, keyword.strip(), offset);
        return Map.of("items", rows.stream().limit(10).toList(), "hasMore", rows.size() > 10);
    }

    /**
     * 查询单条内容最近五十次处理。
     * @param kind 内容类型
     * @param id 内容编号
     * @return 审核记录
     */
    public List<Map<String, Object>> history(String kind, long id) {
        if (!"shops".equals(kind)) isComment(kind, -1);
        return mapper.history(kind, id);
    }

    /**
     * 锁定店铺申请或所属笔记，审核结果与日志一并提交。
     * @param kind 内容类型
     * @param id 目标编号
     * @param actor 平台账号编号
     * @param input 预期状态和审核决定
     * @throws ModerationException 参数错误或内容已变化
     */
    @Transactional("reviewTransactionManager")
    public void decide(String kind, long id, long actor, Decision input) {
        if (id <= 0 || input.state() == null || input.state() < 0 || input.hide() == null) {
            throw new ModerationException(INVALID);
        }
        if (input.reason() == null || input.reason().isBlank() || input.reason().length() > 300) {
            throw new ModerationException(REASON);
        }
        if ("shops".equals(kind)) {
            if (input.state() != 2) throw new ModerationException(INVALID);
            shops.decide(id, input.hide(), input.reason().strip());
            mapper.log(kind, id, actor, 2, input.hide() ? 3 : 0, input.reason().strip());
            return;
        }
        if (input.blogId() == null) throw new ModerationException(INVALID);
        boolean comment = isComment(kind, input.state());
        // 驳回为终态，只有首次通过才投递。已公开笔记沿用隐藏、恢复流程。
        if (!comment && input.state() == 3) throw new ModerationException(INVALID);
        boolean pending = !comment && input.state() == 2;
        int next = input.hide() ? (pending ? 3 : comment ? 2 : 1) : 0;
        long blog = input.blogId();
        if ((!comment && id != blog) || input.state() == next) throw new ModerationException(INVALID);
        if (mapper.lock(blog) == null) throw new ModerationException(STALE);
        int changed = comment ? mapper.comment(blog, id, input.state(), next) : mapper.blog(id, input.state(), next);
        if (changed != 1) throw new ModerationException(STALE);
        if (comment) comments.setCount(blog, comments.visibleCount(blog));
        // 从普通审核入口隐藏时也要关闭关联举报，恢复内容不重开历史工单。
        if (!pending && input.hide()) reports.close(kind, id, actor, input.reason().strip());
        mapper.log(kind, id, actor, input.state(), next, input.reason().strip());
        if (pending && !input.hide()) blogs.distribute(id);
    }
}
