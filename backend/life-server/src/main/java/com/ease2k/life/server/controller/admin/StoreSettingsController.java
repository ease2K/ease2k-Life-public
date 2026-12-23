package com.ease2k.life.server.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.server.StoreRules;
import com.ease2k.life.server.StoreSettings;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 只允许店长管理所属门店的接单条件。
 */
@RestController
@RequestMapping("/admin/merchant/settings")
@RequiresAdminPermission(AdminPermission.ADMIN)
@RequiredArgsConstructor
public class StoreSettingsController {
    private final StoreSettings settings;

    /**
     * 读取当前版本，供保存时复核。
     * @return 登录门店的经营配置
     */
    @GetMapping
    public Result<StoreRules> read() {
        return Result.success(settings.read(MerchantScope.current()));
    }

    /**
     * 更新费用和经营范围。
     * @param rules 页面读取的版本及修改值
     * @return 保存结果
     * @throws com.ease2k.life.server.exception.CheckoutException 参数无效或版本过期
     */
    @PutMapping
    public Result<Void> update(@RequestBody StoreRules rules) {
        settings.update(rules);
        return Result.success();
    }
}
