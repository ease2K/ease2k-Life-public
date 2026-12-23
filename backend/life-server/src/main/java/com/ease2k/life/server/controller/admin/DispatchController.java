package com.ease2k.life.server.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.server.RiderDispatch;
import com.ease2k.life.takeout.result.Result;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 店长配置运力，骑手沿用员工登录，不授予门店订单权限。
 */
@RestController
@RequestMapping("/admin/dispatch")
@RequiresAdminPermission(AdminPermission.ADMIN)
@RequiredArgsConstructor
public class DispatchController {
    private final RiderDispatch dispatch;

    /**
     * 查看门店派单工作台。
     * @return 员工、在途任务和操作记录
     */
    @GetMapping
    public Result<Map<String, Object>> board() {
        return Result.success(dispatch.board());
    }

    /**
     * 设置或移除本店骑手资格。
     * @param employee 员工编号
     * @param input 区域和运力
     * @return 操作结果
     */
    @PutMapping("/riders/{employee}")
    public Result<Void> configure(@PathVariable long employee, @RequestBody RiderDispatch.Profile input) {
        dispatch.configure(employee, input);
        return Result.success();
    }

    /**
     * 手动指派或重派尚未取餐的任务。
     * @param id 订单编号
     * @param revision 任务版本
     * @param rider 骑手编号
     * @return 操作结果
     */
    @PutMapping("/{id}/assign")
    public Result<Void> assign(@PathVariable long id, @RequestParam int revision, @RequestParam long rider) {
        dispatch.assign(id, revision, rider);
        return Result.success();
    }

    /**
     * 仅向当前骑手返回领取的配送信息。
     * @param summary 是否仅查询配置
     * @param response 禁止缓存地址和电话
     * @return 本人工作台
     */
    @GetMapping("/mine")
    @RequiresAdminPermission(AdminPermission.ACCOUNT)
    public Result<Map<String, Object>> desk(@RequestParam(defaultValue = "false") boolean summary,
                                            HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        return Result.success(dispatch.desk(summary));
    }

    /**
     * 切换本人接单状态。
     * @param online 是否上线
     * @return 操作结果
     */
    @PutMapping("/mine")
    @RequiresAdminPermission(AdminPermission.ACCOUNT)
    public Result<Void> availability(@RequestParam boolean online) {
        dispatch.availability(online);
        return Result.success();
    }

    /**
     * 接单、拒单、取餐或送达。
     * @param id 订单编号
     * @param revision 任务版本
     * @param action 操作代码
     * @return 操作结果
     */
    @PutMapping("/mine/{id}")
    @RequiresAdminPermission(AdminPermission.ACCOUNT)
    public Result<Void> act(@PathVariable long id, @RequestParam int revision, @RequestParam String action) {
        dispatch.act(id, revision, action);
        return Result.success();
    }
}
