package com.ease2k.life.server.controller.admin;

import com.ease2k.life.marketing.service.VoucherVerificationService;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 到店核销不接受客户端指定门店和核销员工。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/voucher-orders")
@RequiresAdminPermission(AdminPermission.VOUCHER_VERIFY)
public class VoucherVerificationController {
    private final VoucherVerificationService service;

    /**
     * 预览时顾客只需出示凭证。
     * @param code 核销码
     */
    public record Preview(String code) {}

    /**
     * 确认时要求回传预览订单号。
     * @param code 核销码
     * @param id 订单号
     */
    public record Input(String code, long id) {}

    /**
     * 校验本店凭证。
     * @param input 核销码
     * @return 券面快照
     */
    @PostMapping("/preview")
    public Result<Map<String, Object>> preview(@RequestBody Preview input) {
        return Result.success(service.preview(input.code(), MerchantScope.current(), BaseContext.getCurrentId()));
    }

    /**
     * 确认核销。
     * @param input 凭证与订单
     * @return 核销结果
     */
    @PostMapping("/verify")
    public Result<Void> verify(@RequestBody Input input) {
        service.verify(input.code(), input.id(), MerchantScope.current(), BaseContext.getCurrentId());
        return Result.success();
    }

    /**
     * 查询本店订单。
     * @param page 页号
     * @return 订单列表
     */
    @GetMapping
    public Result<Map<String, Object>> list(@RequestParam(defaultValue = "1") int page) {
        return Result.success(service.page(MerchantScope.current(), 0, page));
    }

    /**
     * 查询本店核销记录。
     * @param page 页号
     * @return 已核销订单
     */
    @GetMapping("/records")
    public Result<Map<String, Object>> records(@RequestParam(defaultValue = "1") int page) {
        return Result.success(service.page(MerchantScope.current(), 3, page));
    }

    /**
     * 读取本店快照。
     * @param id 订单号
     * @return 订单详情
     */
    @GetMapping("/{id}")
    public Result<Map<String, Object>> detail(@PathVariable long id) {
        return Result.success(service.detail(id, MerchantScope.current()));
    }
}
