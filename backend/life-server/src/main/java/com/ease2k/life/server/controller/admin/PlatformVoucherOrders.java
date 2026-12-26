package com.ease2k.life.server.controller.admin;

import com.ease2k.life.marketing.service.VoucherVerificationService;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 平台只读审计，核销仍需本店员工身份。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/platform/voucher-orders")
@RequiresAdminPermission(AdminPermission.PLATFORM_SHOPS)
public class PlatformVoucherOrders {
    private final VoucherVerificationService trades;

    /**
     * 全平台订单查询。
     * @param page 页号
     * @param state 状态筛选
     * @return 订单页
     */
    @GetMapping
    public Result<Map<String, Object>> list(@RequestParam(defaultValue = "1") int page,
                                            @RequestParam(defaultValue = "0") int state) {
        return Result.success(trades.page(null, state, page));
    }

    /**
     * 退款申请和完成记录。
     * @param page 页号
     * @return 退款页
     */
    @GetMapping("/refunds")
    public Result<Map<String, Object>> refunds(@RequestParam(defaultValue = "1") int page) {
        return Result.success(trades.page(null, -1, page));
    }

    /**
     * 展示未完成补偿。
     * @param page 页号
     * @return 事件页
     */
    @GetMapping("/compensations")
    public Result<Map<String, Object>> compensations(@RequestParam(defaultValue = "1") int page) {
        return Result.success(trades.compensations(page));
    }

    /**
     * 展示交易快照。
     * @param id 订单号
     * @return 详情
     */
    @GetMapping("/{id}")
    public Result<Map<String, Object>> detail(@PathVariable long id) {
        return Result.success(trades.detail(id, null));
    }

    /**
     * 展示审计流水。
     * @param id 订单号
     * @return 有序流水列表
     */
    @GetMapping("/{id}/logs")
    public Result<List<Map<String, Object>>> logs(@PathVariable long id) {
        return Result.success(trades.logs(id));
    }
}
