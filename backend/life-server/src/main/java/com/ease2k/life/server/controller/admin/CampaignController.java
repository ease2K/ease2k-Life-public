package com.ease2k.life.server.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.common.page.PageRequest;
import com.ease2k.life.marketing.CampaignInput;
import com.ease2k.life.marketing.CampaignService;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 仅店长可管理营销预算，门店始终取自登录账号。
 */
@RestController
@RequestMapping("/admin/campaigns")
@RequiresAdminPermission(AdminPermission.ADMIN)
@RequiredArgsConstructor
public class CampaignController {
    private final CampaignService campaigns;

    /**
     * 分页查看活动和实际核销成本。
     * @param page 页码
     * @param pageSize 每页条数
     * @return 本店活动分页
     */
    @GetMapping
    public Result<Map<String, Object>> list(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "10") int pageSize) {
        return Result.success(campaigns.list(MerchantScope.current(), new PageRequest(page, pageSize)));
    }

    /**
     * 新建未发布活动。
     * @param input 满减、预算和有效期
     * @return 活动编号
     */
    @PostMapping
    public Result<Long> create(@RequestBody CampaignInput input) {
        return Result.success(campaigns.create(MerchantScope.current(), input));
    }

    /**
     * 状态变更无需重复提交草稿内容。
     * @param expected 打开页面时的活动标识
     * @param input 仅编辑草稿时使用
     */
    public record Change(String expected, CampaignInput input) {}

    /**
     * 更新本店草稿。
     * @param id 活动编号
     * @param change 旧标识和新内容
     * @return 操作结果
     */
    @PutMapping("/{id}")
    public Result<Void> edit(@PathVariable long id, @RequestBody Change change) {
        campaigns.edit(MerchantScope.current(), id, change.expected(), change.input());
        return Result.success();
    }

    /**
     * 发布、暂停、恢复或停止发放。
     * @param id 活动编号
     * @param action 操作码
     * @param change 旧标识
     * @return 操作结果
     */
    @PostMapping("/{id}/{action}")
    public Result<Void> change(@PathVariable long id, @PathVariable String action, @RequestBody Change change) {
        campaigns.change(MerchantScope.current(), id, action, change.expected());
        return Result.success();
    }
}
