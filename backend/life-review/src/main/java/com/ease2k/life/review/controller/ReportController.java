package com.ease2k.life.review.controller;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.service.ReportService;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 登录后举报笔记或评论，身份由点评会话提供。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/reports")
public class ReportController {
    private final ReportService service;

    /**
     * 举报理由。
     * @param reason 用户填写的说明
     */
    public record Input(String reason) {}

    /**
     * 举报本篇笔记或其下的评论。
     * @param blogId 笔记编号
     * @param commentId 评论编号，省略时举报笔记
     * @param input 举报说明
     * @return 受理结果
     */
    @PostMapping({"/{blogId}", "/{blogId}/comments/{commentId}"})
    public Result report(@PathVariable long blogId, @PathVariable(required = false) Long commentId,
                         @RequestBody Input input) {
        service.submit(blogId, commentId, UserHolder.getUser().getId(), input.reason());
        return Result.ok();
    }
}
