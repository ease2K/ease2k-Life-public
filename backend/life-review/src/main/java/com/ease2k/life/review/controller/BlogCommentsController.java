package com.ease2k.life.review.controller;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.service.BlogCommentsService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 笔记评论与二级回复
 */
@RestController
@RequestMapping("/blog-comments")
@Tag(name = "笔记评论")
@RequiredArgsConstructor
public class BlogCommentsController {
    private final BlogCommentsService service;

    /**
     * 仅接收正文和回复对象，作者、楼层和计数由服务端确定
     * @param content 评论正文
     * @param answerId 被回复的评论 ID
     */
    public record Input(String content, Long answerId) {}

    /**
     * 查询评论或指定楼层的回复
     * @param blogId 笔记 ID
     * @param parent 根评论 ID，零表示一级列表
     * @param current 从一开始的页码
     * @param sort latest 按时间，hot 按点赞数
     * @return 当前页、是否还有下一页及全篇可见评论数
     */
    @GetMapping("/of/{blogId}")
    public Result list(@PathVariable long blogId,
                       @RequestParam(defaultValue = "0") long parent,
                       @RequestParam(defaultValue = "1") int current,
                       @RequestParam(defaultValue = "latest") String sort) {
        return Result.ok(service.list(blogId, parent, current, sort));
    }

    /**
     * 发表评论或回复，由服务端推导根评论
     * @param blogId 笔记 ID
     * @param input 正文和可选的被回复评论 ID
     * @return 新评论 ID
     */
    @PostMapping("/{blogId}")
    public Result publish(@PathVariable long blogId,
                       @RequestBody Input input) {
        return Result.ok(service.publish(blogId, input.content(), input.answerId()));
    }

    /**
     * 作者逻辑删除评论，保留其他用户的回复
     * @param blogId 笔记 ID
     * @param id 评论 ID
     * @return 操作结果
     */
    @DeleteMapping("/{blogId}/item/{id}")
    public Result removeComment(@PathVariable long blogId,
                       @PathVariable long id) {
        service.removeComment(blogId, id);
        return Result.ok();
    }

    /**
     * 设置评论点赞目标状态
     * @param blogId 笔记 ID
     * @param id 评论 ID
     * @param liked 是否点赞
     * @return 最新点赞数
     */
    @PutMapping("/{blogId}/item/{id}/like")
    public Result like(@PathVariable long blogId,
                       @PathVariable long id,
                       @RequestParam boolean liked) {
        return Result.ok(service.like(blogId, id, liked));
    }
}
