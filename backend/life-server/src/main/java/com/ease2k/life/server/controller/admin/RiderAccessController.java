package com.ease2k.life.server.controller.admin;

import com.ease2k.life.server.RiderDispatch;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 首次改密前仅返回本人是否为本店骑手，不读取配送任务。
 */
@RestController
@RequiredArgsConstructor
public class RiderAccessController {
    private final RiderDispatch dispatch;

    /**
     * 身份和门店由现有员工认证链路绑定，平台账号无门店。
     * @return 当前员工是否具有骑手资格
     */
    @GetMapping("/admin/employee/rider-access")
    @RequiresAdminPermission(AdminPermission.ACCOUNT)
    public Result<Boolean> access() {
        return Result.success(com.ease2k.life.takeout.authorization.MerchantScope.current() != null
                && dispatch.desk(true).containsKey("profile"));
    }
}
