package com.ease2k.life.review.controller;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.service.FollowService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户关注管理
 */
@RestController
@RequestMapping("/follow")
@Tag(name = "用户关注相关接口", description = "用户关注关系管理")
@RequiredArgsConstructor
public class FollowController {
    private final FollowService follows;

    /**
     * 设置关注状态，重复提交同一目标保持幂等
     * @param id 对方用户 ID
     * @param following 是否关注
     * @return 操作后的关注状态
     * @throws com.ease2k.life.review.exception.FollowException 自关注、用户不存在或写入失败
     */
    @PutMapping("/{id}/{following}")
    public Result change(@PathVariable Long id, @PathVariable boolean following) {
        return Result.ok(follows.change(id, following));
    }

    /**
     * 查询当前用户是否已关注对方
     * @param id 对方用户 ID
     * @return 当前关注状态
     */
    @GetMapping("/or/not/{id}")
    public Result isFollowing(@PathVariable Long id) {
        return Result.ok(follows.isFollowing(id));
    }

    /**
     * 查询双方共同关注的用户
     * @param id 对方用户 ID
     * @return 共同关注的公开资料
     */
    @GetMapping("/common/{id}")
    public Result common(@PathVariable Long id) {
        return Result.ok(follows.common(id));
    }
}
