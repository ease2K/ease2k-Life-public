package com.ease2k.life.takeout.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.entity.Employee;
import com.ease2k.life.takeout.interceptor.JwtTokenAdminInterceptor;
import org.springframework.web.bind.annotation.RequestAttribute;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.takeout.service.WorkspaceService;
import com.ease2k.life.takeout.vo.BusinessDataVO;
import com.ease2k.life.takeout.vo.DishOverViewVO;
import com.ease2k.life.takeout.vo.OrderOverViewVO;
import com.ease2k.life.takeout.vo.SetmealOverViewVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/workspace")
@RequiresAdminPermission(AdminPermission.DASHBOARD)
@Tag(name = "工作台接口")
@RequiredArgsConstructor
public class WorkspaceController {

    private final WorkspaceService workspaceService;

    public record Overview(BusinessDataVO business, OrderOverViewVO orders,
                           DishOverViewVO dishes, SetmealOverViewVO setmeals) {}

    /**
     * 工作台权限只允许查询概览，营业额和客单价需要报表权限。
     * @param employee 当前员工
     * @return 经授权的概览
     */
    @GetMapping("/overview")
    public Result<Overview> overview(
            @RequestAttribute(JwtTokenAdminInterceptor.EMPLOYEE_ACCESS_ATTRIBUTE) Employee employee) {
        BusinessDataVO business = AdminPermission.REPORTS.allows(employee) ? workspaceService.getBusinessData() : null;
        return Result.success(new Overview(business, workspaceService.getOrdersOverview(),
                workspaceService.getDishesOverview(), workspaceService.getSetmealsOverview()));
    }

    /**
     * 查询今日运营数据，需要报表权限。
     * @return 今日经营指标
     */
    @RequiresAdminPermission(AdminPermission.REPORTS)
    @GetMapping("/businessData")
    @Operation(summary = "查询今日运营数据")
    public Result<BusinessDataVO> businessData() {
        return Result.success(workspaceService.getBusinessData());
    }

    /**
     * 查询订单总览
     * @return
     */
    @GetMapping("/overviewOrders")
    @Operation(summary = "查询订单总览")
    public Result<OrderOverViewVO> overviewOrders() {
        return Result.success(workspaceService.getOrdersOverview());
    }

    /**
     * 查询菜品总览
     * @return
     */
    @GetMapping("/overviewDishes")
    @Operation(summary = "查询菜品总览")
    public Result<DishOverViewVO> overviewDishes() {
        return Result.success(workspaceService.getDishesOverview());
    }

    /**
     * 查询套餐总览
     * @return
     */
    @GetMapping("/overviewSetmeals")
    @Operation(summary = "查询套餐总览")
    public Result<SetmealOverViewVO> overviewSetmeals() {
        return Result.success(workspaceService.getSetmealsOverview());
    }
}
