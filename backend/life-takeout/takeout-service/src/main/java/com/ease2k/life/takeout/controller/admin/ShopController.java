package com.ease2k.life.takeout.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.takeout.service.ShopStatusService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 门店手动营业开关，实际接单还需满足营业时段。
 */
@RestController("adminShopController")
@RequestMapping("/admin/shop")
@RequiresAdminPermission(AdminPermission.SHOP_STATUS)
@Tag(name = "Shop", description = "商店管理")
@Slf4j
@RequiredArgsConstructor
public class ShopController {

    // 必需依赖由构造器统一注入。
    private final ShopStatusService shopStatusService;

    /**
     * 设置商店状态
     * @param status 手动开关
     * @return 设置结果
     */
    @PutMapping("/{status}")
    @Operation(summary = "设置商店状态", description = "设置商店的状态，例如开启或关闭。")
    public Result setStatus(@PathVariable Integer status) {
        log.info("设置商店状态为: {}", status == 1 ? "营业中" : "打烊中");
        shopStatusService.setStatus(status);
        return Result.success();
    }

    /**
     * 获取手动营业开关
     * @return 开关状态
     */
    @Operation(summary = "获取商店状态", description = "获取商店的当前状态，0 表示打烊中，1 表示营业中。")
    @GetMapping("/status")
    @RequiresAdminPermission(AdminPermission.ACCOUNT)
    public Result<Integer> getStatus() {
        Integer status = shopStatusService.manualStatus();
        // 高频操作仅在调试时记录。
        log.debug("获取商店状态: {}", status == 1 ? "营业中" : "打烊中");
        return Result.success(status);
    }
}
