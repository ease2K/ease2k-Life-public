package com.ease2k.life.server.controller.admin;

import com.ease2k.life.review.service.ModerationService;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 平台专用审核入口，隐藏内容和操作记录不允许代理缓存。
 */
@RestController
@RequestMapping("/admin/platform/moderation/{kind}")
@RequiresAdminPermission(AdminPermission.PLATFORM_SHOPS)
@RequiredArgsConstructor
public class ModerationController {
    private final ModerationService service;

    /**
     * 分页查看待处理内容。
     * @param kind 内容类型
     * @param state 状态筛选
     * @param keyword 搜索词
     * @param page 页号
     * @return 审核队列
     */
    @GetMapping
    public ResponseEntity<Result<Map<String, Object>>> queue(@PathVariable String kind,
            @RequestParam(defaultValue = "-1") int state, @RequestParam(defaultValue = "") String keyword,
            @RequestParam(defaultValue = "1") int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.success(service.queue(kind, state, keyword, page)));
    }

    /**
     * 查看历史决定。
     * @param kind 内容类型
     * @param id 内容编号
     * @return 处理记录
     */
    @GetMapping("/{id}/history")
    public ResponseEntity<Result<List<Map<String, Object>>>> history(@PathVariable String kind, @PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(service.history(kind, id)));
    }

    /**
     * 审核人从当前平台会话取得。
     * @param kind 内容类型
     * @param id 内容编号
     * @param input 审核决定
     * @return 处理结果
     */
    @PutMapping("/{id}")
    public Result<Void> decide(@PathVariable String kind, @PathVariable long id,
                               @RequestBody ModerationService.Decision input) {
        service.decide(kind, id, BaseContext.getCurrentId(), input);
        return Result.success();
    }
}
