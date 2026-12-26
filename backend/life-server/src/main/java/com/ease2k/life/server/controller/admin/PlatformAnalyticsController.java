package com.ease2k.life.server.controller.admin;

import com.ease2k.life.server.analytics.AnalyticsRange;
import com.ease2k.life.server.analytics.AnalyticsCacheService;
import com.ease2k.life.server.analytics.PlatformAnalyticsService;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 仅平台账号通过改密检查后才能查询全站统计。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/platform/analytics")
@RequiresAdminPermission(AdminPermission.PLATFORM_ANALYTICS)
public class PlatformAnalyticsController {
    private final PlatformAnalyticsService service;
    private final AnalyticsCacheService cache;

    /**
     * 读取指定主题。
     * @param section 主题
     * @param range 预设周期
     * @param startDate 自定义起点
     * @param endDate 自定义终点
     * @return 聚合数据
     */
    @GetMapping("/{section:overview|users|merchants|takeout|vouchers|content}")
    public Result<Map<String, Object>> report(@PathVariable String section,
            @RequestParam(defaultValue = "LAST_7_DAYS") String range,
            @RequestParam(required = false) String startDate, @RequestParam(required = false) String endDate) {
        var window = AnalyticsRange.resolve(range, startDate, endDate, LocalDateTime.now(AnalyticsRange.ZONE));
        return Result.success(cache.get(section, window, () -> service.report(section, window)));
    }

    /**
     * 分页读取跨店排行。
     * @param kind 指标
     * @param page 页号
     * @param size 每页条数
     * @param range 统计周期
     * @param startDate 自定义起点
     * @param endDate 自定义终点
     * @return 排名列表
     */
    @GetMapping("/rankings")
    public Result<Map<String, Object>> rankings(@RequestParam(defaultValue = "netFen") String kind,
            @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "LAST_7_DAYS") String range,
            @RequestParam(required = false) String startDate, @RequestParam(required = false) String endDate) {
        var window = AnalyticsRange.resolve(range, startDate, endDate, LocalDateTime.now(AnalyticsRange.ZONE));
        service.validateRanking(kind, page, size);
        String key = "rankings:" + kind + ":" + page + ":" + size;
        return Result.success(cache.get(key, window, () -> service.rankings(window, kind, page, size)));
    }

    /**
     * 独立读取待办，不接受历史日期。
     * @return 实时队列
     */
    @GetMapping("/todos")
    public Result<Map<String, Object>> todos() {
        return Result.success(cache.get("todos", null, service::todos));
    }
}
