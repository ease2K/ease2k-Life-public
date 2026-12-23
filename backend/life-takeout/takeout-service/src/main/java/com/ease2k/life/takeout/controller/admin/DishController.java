package com.ease2k.life.takeout.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.dto.DishDTO;
import com.ease2k.life.takeout.dto.DishPageQueryDTO;
import com.ease2k.life.takeout.entity.Dish;
import com.ease2k.life.takeout.result.PageResult;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.takeout.service.DishService;
import com.ease2k.life.takeout.vo.DishVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 菜品管理
 */
@RestController
@RequestMapping("/admin/dish")
@RequiresAdminPermission(AdminPermission.CATALOG_EDIT)
@Tag(name = "菜品管理", description = "菜品相关操作")
@Slf4j
@RequiredArgsConstructor
public class DishController {

    // 必需依赖由构造器统一注入。
    private final DishService dishService;

    /**
     * 新增菜品
     *
     * @param dishDTO
     * @return
     */
    @PostMapping
    @Operation(summary = "新增菜品", description = "新增菜品")
    public Result save(@RequestBody DishDTO dishDTO) {
        log.info("新增菜品");
        dishService.saveWithFlavor(dishDTO);
        return Result.success();
    }

    /**
     * 菜品分页查询
     *
     * @param dishPageQueryDTO 分页与筛选条件
     * @return 菜品分页结果
     */
    @RequiresAdminPermission(AdminPermission.CATALOG_VIEW)
    @GetMapping("/page")
    @Operation(summary = "菜品分页查询", description = "菜品分页查询")
    public Result<PageResult> page(DishPageQueryDTO dishPageQueryDTO) {
        // 高频操作仅在调试时记录。
        log.debug("菜品分页查询");
        PageResult pageResult = dishService.pageQuery(dishPageQueryDTO);
        return Result.success(pageResult);
    }

    /**
     * 根据分类id查询在售菜品
     *
     * @param categoryId 分类编号
     * @return 在售菜品
     */
    @RequiresAdminPermission(AdminPermission.CATALOG_VIEW)
    @GetMapping("/list")
    @Operation(summary = "根据分类id查询在售菜品")
    public Result<List<Dish>> list(@RequestParam("categoryId") Long categoryId) {
        return Result.success(dishService.list(categoryId));
    }

    /**
     * 菜品批量删除
     *
     * @return
     */
    @DeleteMapping
    @Operation(summary = "菜品批量删除", description = "批量删除菜品")
    public Result delete(@RequestParam List<Long> ids) {
        log.info("菜品批量删除: {}", ids);
        dishService.deleteBatch(ids);
        return Result.success();
    }

    /**
     * 根据id查询菜品和对应的口味
     *
     * @param id 菜品编号
     * @return 菜品及口味信息
     */
    @RequiresAdminPermission(AdminPermission.CATALOG_VIEW)
    @GetMapping("/{id}")
    @Operation(summary = "根据id查询菜品", description = "根据id查询菜品")
    public Result<DishVO> getById(@PathVariable Long id) {
        log.debug("根据id查询菜品: {}", id);
        return Result.success(dishService.getByIdWithFlavor(id));
    }

    /**
     * 修改菜品
     *
     * @param dishDTO
     * @return
     */
    @PutMapping
    @Operation(summary = "修改菜品", description = "修改菜品")
    public Result update(@RequestBody DishDTO dishDTO) {
        log.info("修改菜品");
        dishService.updateWithFlavor(dishDTO);
        return Result.success();
    }

    @PostMapping("/status/{status}")
    @Operation(summary = "菜品起售、停售")
    public Result<Void> startOrStop(@PathVariable("status") Integer status, @RequestParam("id") Long id) {
        log.info("修改菜品售卖状态: id={}, status={}", id, status);
        dishService.startOrStop(status, id);
        return Result.success();
    }
}
