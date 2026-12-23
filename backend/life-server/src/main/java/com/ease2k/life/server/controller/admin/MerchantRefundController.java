package com.ease2k.life.server.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.server.OrderRefunds;
import com.ease2k.life.common.page.PageRequest;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 店长审核本店退款。
 */
@RestController
@RequestMapping("/admin/refunds")
@RequiresAdminPermission(AdminPermission.ADMIN)
@RequiredArgsConstructor
public class MerchantRefundController {
    private final OrderRefunds refunds;

    /**
     * 查询授权范围内的售后记录。
     * @param page 页码
     * @param pageSize 每页条数
     * @return 当前页和总数
     */
    @GetMapping
    public Result<Map<String, Object>> list(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "10") int pageSize) {
        return Result.success(refunds.list(new PageRequest(page, pageSize), false));
    }

    /**
     * 审核范围由接口权限决定，忽略客户端身份字段。
     * @param id 订单主键
     * @param input 裁决和说明
     * @return 审核结果
     */
    @PostMapping("/{id}/decision")
    public Result<Void> decide(@PathVariable long id, @RequestBody OrderRefunds.Decision input) {
        refunds.decide(id, input, false);
        return Result.success();
    }
}
