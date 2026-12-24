package com.ease2k.life.server.controller.admin;

import com.ease2k.life.review.service.ReviewUserService;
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
 * 平台专用用户目录，禁止缓存用户信息。
 */
@RestController
@RequestMapping("/admin/platform/review-users")
@RequiresAdminPermission(AdminPermission.PLATFORM_SHOPS)
@RequiredArgsConstructor
public class ReviewUserController {
    private final ReviewUserService service;

    /**
     * 分页检索点评用户。
     * @param keyword 昵称或用户编号
     * @param banned 封禁筛选，空表示所有账号
     * @param reportedOnly 仅查看有待处理举报的用户
     * @param page 页号
     * @return 脱敏用户列表
     */
    @GetMapping
    public ResponseEntity<Result<Map<String, Object>>> list(@RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) Boolean banned, @RequestParam(defaultValue = "false") boolean reportedOnly,
            @RequestParam(defaultValue = "1") int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.success(service.list(keyword, banned, reportedOnly, page)));
    }

    /**
     * 按当前平台会话记录封禁或解封。
     * @param id 用户编号
     * @param input 状态变更
     * @return 处理结果
     */
    @PutMapping("/{id}")
    public Result<Void> change(@PathVariable long id, @RequestBody ReviewUserService.Change input) {
        service.change(id, BaseContext.getCurrentId(), input);
        return Result.success();
    }

    /**
     * 查看账号处理记录。
     * @param id 用户编号
     * @return 最近的变更
     */
    @GetMapping("/{id}/history")
    public ResponseEntity<Result<List<Map<String, Object>>>> history(@PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(service.history(id)));
    }
}
