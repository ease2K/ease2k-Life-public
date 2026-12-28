package com.ease2k.life.server.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.merchant.MerchantAccountService;
import com.ease2k.life.merchant.MerchantCatalogService;
import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.server.StockException;
import com.ease2k.life.server.mapper.MerchantStockMapper;
import com.ease2k.life.server.StockMessageConstant;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.takeout.vo.EmployeeCreatedVO;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 门店由登录员工确定，客户端不能指定其他商户。
 */
@RestController
@RequestMapping("/admin/merchant")
@RequiredArgsConstructor
public class MerchantController {
    private final MerchantAccountService accounts;
    private final JdbcTemplate db;
    private final MerchantCatalogService catalog;
    private final MerchantStockMapper inventory;

    /**
     * 显示当前员工所属店铺。
     * @return 门店名称和编号
     */
    @GetMapping("/current")
    @RequiresAdminPermission(AdminPermission.ACCOUNT)
    public Result<Map<String, Object>> current() {
        return Result.success(catalog.summary(MerchantScope.current()));
    }

    /**
     * 商品编号在菜品、套餐两类中可能重复。
     * @return 本店可售库存
     */
    @GetMapping("/stock")
    @RequiresAdminPermission(AdminPermission.CATALOG_VIEW)
    public Result<List<Map<String, Object>>> stock() {
        return Result.success(inventory.list(MerchantScope.current()));
    }

    /**
     * 库存编辑保留页面读取的原值，防止覆盖下单或取消导致的数量变化。
     * @param kind 商品类型
     * @param productId 商品编号
     * @param expected 读取时的库存
     * @param available 新库存
     */
    public record Edit(String kind, Long productId, Long expected, Long available) {}

    /**
     * 单条条件更新同时校验归属和库存，-1 表示不限量。
     * @param edit 调整内容
     * @return 调整结果
     * @throws StockException 参数错误或库存已变化
     */
    @PutMapping("/stock")
    @RequiresAdminPermission(AdminPermission.STOCK_EDIT)
    public Result<Void> update(@RequestBody Edit edit) {
        if (!("dish".equals(edit.kind()) || "setmeal".equals(edit.kind())) || edit.productId() == null
                || edit.expected() == null || edit.available() == null || edit.available() < -1
                || edit.available() > Integer.MAX_VALUE) {
            throw new StockException(StockMessageConstant.INVALID);
        }
        if (db.update("UPDATE life_stock SET available=? WHERE merchant_id=? AND kind=? AND product_id=? AND available=?",
                edit.available(), MerchantScope.current(), edit.kind(), edit.productId(), edit.expected()) != 1) {
            throw new StockException(StockMessageConstant.CHANGED);
        }
        return Result.success();
    }

    /**
     * 店长只能重置所属店铺的普通员工密码。
     * @param id 员工编号
     * @return 不可缓存的新密码
     */
    @PostMapping("/staff/{id}/reset-password")
    @RequiresAdminPermission(AdminPermission.ADMIN)
    public ResponseEntity<Result<EmployeeCreatedVO>> resetStaff(@PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.success(new EmployeeCreatedVO(accounts.resetStaff(id))));
    }

    /**
     * 使目标账号的全部现有登录会话失效。
     * @param id 目标账号编号
     * @return 操作结果
     */
    @PostMapping("/staff/{id}/revoke")
    @RequiresAdminPermission(AdminPermission.ADMIN)
    public Result<Void> revoke(@PathVariable long id) {
        accounts.revoke(null, id);
        return Result.success();
    }
}
