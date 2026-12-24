package com.ease2k.life.server.controller.admin;

import com.ease2k.life.review.service.ReportService;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 平台专用审核入口，隐藏内容和操作记录不允许代理缓存。
 */
@RestController
@RequestMapping("/admin/platform/review-reports")
@RequiresAdminPermission(AdminPermission.PLATFORM_SHOPS)
@RequiredArgsConstructor
public class ReviewReportController {
    private final ReportService service;

    /**
     * 处理内容举报。
     * @param hide 是否隐藏被举报内容
     * @param reason 处理说明
     */
    public record Decision(Boolean hide, String reason) {}

    /**
     * 分页查看举报。
     * @param state 状态
     * @param author 作者编号
     * @param page 页号
     * @return 举报队列
     */
    @GetMapping
    public ResponseEntity<Result<Map<String, Object>>> queue(@RequestParam(defaultValue = "PENDING") String state,
            @RequestParam(defaultValue = "0") long author, @RequestParam(defaultValue = "1") int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(service.queue(state, author, page)));
    }

    /**
     * 平台记录处理结果，处理人取自会话。
     * @param id 举报单编号
     * @param input 处理决定
     * @return 处理结果
     */
    @PutMapping("/{id}")
    public Result<Void> decide(@PathVariable long id, @RequestBody Decision input) {
        service.decide(id, BaseContext.getCurrentId(), input.hide(), input.reason());
        return Result.success();
    }
}
