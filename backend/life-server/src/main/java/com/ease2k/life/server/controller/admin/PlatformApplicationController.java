package com.ease2k.life.server.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.merchant.MerchantApplicationService;
import com.ease2k.life.common.page.PageRequest;
import com.ease2k.life.takeout.result.PageResult;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.takeout.vo.EmployeeCreatedVO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 仅平台管理员可以核实经营资料和开通外卖。
 */
@RestController
@RequestMapping("/admin/platform/applications")
@RequiresAdminPermission(AdminPermission.PLATFORM_SHOPS)
@RequiredArgsConstructor
public class PlatformApplicationController {
    private final MerchantApplicationService applications;

    /**
     * 按申请状态分页，联系信息不得缓存。
     * @param state 状态筛选
     * @param page 页码
     * @param pageSize 每页条数
     * @return 审核队列
     */
    @GetMapping
    public ResponseEntity<Result<PageResult>> queue(@RequestParam(defaultValue = "PENDING") String state,
                                                    @RequestParam(defaultValue = "1") int page,
                                                    @RequestParam(defaultValue = "10") int pageSize) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(
                PageResult.from(applications.queue(state, new PageRequest(page, pageSize)))));
    }

    /**
     * 认证店铺沿用商家账号，仅历史店铺在本次响应中返回初始密码。
     * @param id 申请编号
     * @param input 审核结果、意见与店长账号
     * @return 审核结果
     */
    @PostMapping("/{id}/decision")
    public ResponseEntity<Result<EmployeeCreatedVO>> decide(@PathVariable long id,
                                                            @RequestBody MerchantApplicationService.Decision input) {
        String password = applications.decide(id, input);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.success(password == null ? null : new EmployeeCreatedVO(password)));
    }
}
