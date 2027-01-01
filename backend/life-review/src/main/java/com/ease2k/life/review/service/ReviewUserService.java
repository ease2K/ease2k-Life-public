package com.ease2k.life.review.service;

import com.ease2k.life.review.constant.ReviewUserMessageConstant;
import com.ease2k.life.review.exception.ReviewUserException;
import com.ease2k.life.review.mapper.ReviewUserMapper;
import com.ease2k.life.user.service.PlatformSessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * 平台点评用户目录，只提供审核需要的信息。
 */
@Service
@RequiredArgsConstructor
public class ReviewUserService {
    private final ReviewUserMapper mapper;
    private final PlatformSessionService sessions;

    /**
     * 每页展示十人，多取一人判断是否可翻页。
     * @param keyword 昵称或用户编号
     * @param banned 封禁筛选，空表示所有账号
     * @param reportedOnly 是否只看有待处理举报的用户
     * @param page 页号
     * @return 用户摘要和翻页标记
     * @throws ReviewUserException 页码或关键词不合法
     */
    public Map<String, Object> list(String keyword, Boolean banned, boolean reportedOnly, int page) {
        if (page < 1 || keyword.length() > 64) {
            throw new ReviewUserException(ReviewUserMessageConstant.INVALID);
        }
        var rows = mapper.list(keyword.strip(), banned, reportedOnly, (page - 1L) * 10);
        return Map.of("items", rows.stream().limit(10).toList(), "hasMore", rows.size() > 10);
    }

    /**
     * 用户状态变化必须附处理原因。
     * @param revision 当前版本
     * @param banned 是否封禁
     * @param reason 原因
     */
    public record Change(Long revision, Boolean banned, String reason) {}

    /**
     * 账号版本和日志一起提交，封禁与解封不改变历史内容的可见性。
     * @param id 用户编号
     * @param actor 平台账号编号
     * @param input 变更请求
     * @throws ReviewUserException 原因缺失或账号状态过期
     */
    @Transactional("reviewTransactionManager")
    public void change(long id, long actor, Change input) {
        if (input.reason() == null || input.reason().isBlank() || input.reason().length() > 300) {
            throw new ReviewUserException(ReviewUserMessageConstant.REASON);
        }
        if (input.revision() == null || input.banned() == null || mapper.change(id, input.revision(), input.banned()) != 1) {
            throw new ReviewUserException(ReviewUserMessageConstant.STALE);
        }
        mapper.log(id, input.revision() + 1, input.banned(), actor, input.reason().strip());
        sessions.evictRevision(id);
    }

    /**
     * 查看账号状态变更。
     * @param id 用户编号
     * @return 处理记录
     */
    public List<Map<String, Object>> history(long id) {
        return mapper.history(id);
    }
}
