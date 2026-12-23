package com.ease2k.life.takeout.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.dto.CategoryDTO;
import com.ease2k.life.takeout.dto.CategoryPageQueryDTO;
import com.ease2k.life.takeout.entity.Category;
import com.ease2k.life.takeout.result.PageResult;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.takeout.service.CategoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;

/**
 * 分类管理
 */
@RestController
@RequestMapping("/admin/category")
@RequiresAdminPermission(AdminPermission.CATALOG_EDIT)
@Tag(name = "分类相关接口", description = "管理端菜品和套餐分类管理")
@Slf4j
@RequiredArgsConstructor
public class CategoryController {

    // 必需依赖由构造器统一注入。
    private final CategoryService categoryService;

    /**
     * 新增分类
     * @param categoryDTO
     * @return
     */
    @PostMapping
    @Operation(summary = "新增分类", description = "新增菜品或套餐分类，默认禁用")
    public Result<String> save(@RequestBody CategoryDTO categoryDTO){
        log.info("新增分类");
        categoryService.save(categoryDTO);
        return Result.success();
    }

    /**
     * 分类分页查询
     * @param categoryPageQueryDTO 分页与筛选条件
     * @return 分类分页结果
     */
    @RequiresAdminPermission(AdminPermission.CATALOG_VIEW)
    @GetMapping("/page")
    @Operation(summary = "分类分页查询", description = "按分类名称和类型筛选并分页查询")
    public Result<PageResult> page(CategoryPageQueryDTO categoryPageQueryDTO){
        // 高频操作仅在调试时记录。
        log.debug("分页查询");
        PageResult pageResult = categoryService.pageQuery(categoryPageQueryDTO);
        return Result.success(pageResult);
    }

    /**
     * 删除分类
     * @param id
     * @return
     */
    @DeleteMapping
    @Operation(summary = "删除分类", description = "根据 ID 删除未关联菜品或套餐的分类")
    public Result<String> deleteById(Long id){
        log.info("删除分类：{}", id);
        categoryService.deleteById(id);
        return Result.success();
    }

    /**
     * 修改分类
     * @param categoryDTO
     * @return
     */
    @PutMapping
    @Operation(summary = "修改分类", description = "根据 ID 修改分类信息")
    public Result<String> update(@RequestBody CategoryDTO categoryDTO){
        categoryService.update(categoryDTO);
        return Result.success();
    }

    /**
     * 启用、禁用分类
     * @param status
     * @param id
     * @return
     */
    @PostMapping("/status/{status}")
    @Operation(summary = "启用或禁用分类", description = "根据 ID 更新分类状态，1 为启用，0 为禁用")
    public Result<String> startOrStop(@PathVariable("status") Integer status, Long id){
        categoryService.startOrStop(status,id);
        return Result.success();
    }

    /**
     * 根据类型查询分类
     * @param type 分类类型
     * @return 已启用的分类
     */
    @RequiresAdminPermission(AdminPermission.CATALOG_VIEW)
    @GetMapping("/list")
    @Operation(summary = "根据类型查询分类", description = "按类型查询已启用的分类")
    public Result<List<Category>> list(Integer type){
        List<Category> list = categoryService.list(type);
        return Result.success(list);
    }
}
