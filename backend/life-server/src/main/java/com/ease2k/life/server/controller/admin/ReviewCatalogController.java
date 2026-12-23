package com.ease2k.life.server.controller.admin;

import com.ease2k.life.merchant.ReviewCatalogService;
import com.ease2k.life.merchant.ReviewCatalogService.*;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 点评资料维护沿用平台权限，不接受商户或点评顾客身份。
 */
@RestController
@RequestMapping("/admin/platform/catalog")
@RequiresAdminPermission(AdminPermission.PLATFORM_SHOPS)
@RequiredArgsConstructor
public class ReviewCatalogController {
    private final ReviewCatalogService catalog;

    /**
     * 读取编辑前的商铺快照。
     * @param id 商铺编号
     * @return 可编辑字段
     */
    @GetMapping("/shops/{id}")
    public Result<Profile> profile(@PathVariable long id) {
        return Result.success(catalog.profile(id));
    }

    /**
     * 保存点评资料。
     * @param id 商铺编号
     * @param edit 原值与新值
     * @return 保存结果
     */
    @PutMapping("/shops/{id}")
    public Result<Void> edit(@PathVariable long id, @RequestBody Edit edit) {
        catalog.edit(id, edit);
        return Result.success();
    }

    /**
     * 查看在用与空闲分类。
     * @return 分类统计
     */
    @GetMapping("/categories")
    public Result<List<Category>> categories() {
        return Result.success(catalog.categories());
    }

    /**
     * 添加分类。
     * @param edit 分类资料
     * @return 分类编号
     */
    @PostMapping("/categories")
    public Result<Long> create(@RequestBody TypeEdit edit) {
        return Result.success(catalog.saveType(null, edit));
    }

    /**
     * 编辑分类。
     * @param id 分类编号
     * @param edit 新旧资料
     * @return 分类编号
     */
    @PutMapping("/categories/{id}")
    public Result<Long> update(@PathVariable long id, @RequestBody TypeEdit edit) {
        return Result.success(catalog.saveType(id, edit));
    }

    /**
     * 移除未使用的分类。
     * @param id 分类编号
     * @param original 确认删除的分类
     * @return 删除结果
     */
    @DeleteMapping("/categories/{id}")
    public Result<Void> remove(@PathVariable long id, @RequestBody Category original) {
        catalog.removeType(id, original);
        return Result.success();
    }

    /**
     * 查看城市和商圈覆盖范围。
     * @return 商铺分组
     */
    @GetMapping("/regions")
    public Result<List<Region>> regions() {
        return Result.success(catalog.regions());
    }

    /**
     * 更正城市或商圈归属。
     * @param move 原范围和目标
     * @return 更新结果
     */
    @PutMapping("/regions")
    public Result<Void> move(@RequestBody Move move) {
        catalog.move(move);
        return Result.success();
    }
}
