package com.ease2k.life.server.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.merchant.MerchantAccountService;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.merchant.PlatformShopService;
import com.ease2k.life.takeout.result.PageResult;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.takeout.vo.EmployeeCreatedVO;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 仅平台角色可以检索跨店目录或变更外卖服务。
 */
@RestController
@RequestMapping("/admin/platform/shops")
@RequiresAdminPermission(AdminPermission.PLATFORM_SHOPS)
@RequiredArgsConstructor
public class PlatformShopController {
    private final MerchantAccountService accounts;
    private final PlatformShopService shops;

    /**
     * 平台按周期查看全部已开通过外卖的门店业绩。
     * @param days 含今天的自然日数
     * @return 仅限平台查看的门店汇总
     */
    @GetMapping("/performance")
    public ResponseEntity<Result<List<PlatformShopService.Performance>>> performance(
            @RequestParam(defaultValue = "7") int days) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.success(shops.performance(days)));
    }

    /**
     * 分页查看点评商铺及其服务状态。
     * @param keyword 名称、地址或编号
     * @param city 城市
     * @param service 服务状态
     * @param page 页码
     * @param pageSize 每页条数
     * @return 商铺列表
     */
    @GetMapping
    public Result<PageResult> list(@RequestParam(defaultValue = "") String keyword,
                                   @RequestParam(defaultValue = "") String city,
                                   @RequestParam(defaultValue = "ALL") String service,
                                   @RequestParam(defaultValue = "1") int page,
                                   @RequestParam(defaultValue = "10") int pageSize) {
        return Result.success(PageResult.from(shops.list(keyword, city, service, page, pageSize)));
    }

    /**
     * 首次开通所需资料。
     * @param username 店长账号
     */
    public record Registration(String username) {}

    /**
     * 为认证商家启用经营权限，历史店铺创建首个店长账号。
     * @param id 点评商铺编号
     * @param registration 店长资料
     * @return 仅历史店铺返回禁止缓存的初始密码
     */
    @PostMapping("/{id}/takeout")
    public ResponseEntity<Result<EmployeeCreatedVO>> activate(@PathVariable long id,
                                                              @RequestBody Registration registration) {
        String password = shops.activate(id, registration.username());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.success(password == null ? null : new EmployeeCreatedVO(password)));
    }

    /**
     * 已开通店铺的服务开关。
     * @param enabled 是否启用
     */
    public record Change(Boolean enabled) {}

    /**
     * 停用或恢复已有服务，保留原账号及经营资料。
     * @param id 点评商铺编号
     * @param change 目标状态
     * @return 处理结果
     */
    @PutMapping("/{id}/takeout")
    public Result<Void> change(@PathVariable long id, @RequestBody Change change) {
        shops.change(id, change.enabled());
        return Result.success();
    }

    /**
     * 查看指定商铺的店长账号。
     * @param shop 商铺编号
     * @return 店长目录
     */
    @GetMapping("/{shop}/owners")
    public Result<List<MerchantAccountService.Owner>> owners(@PathVariable long shop) {
        return Result.success(accounts.owners(shop));
    }

    /**
     * 独立启停店长账号。
     * @param shop 商铺编号
     * @param id 店长编号
     * @param change 目标状态
     * @return 操作结果
     */
    @PutMapping("/{shop}/owners/{id}/status")
    public Result<Void> ownerStatus(@PathVariable long shop, @PathVariable long id, @RequestBody Change change) {
        accounts.change(shop, id, change.enabled());
        return Result.success();
    }

    /**
     * 平台重置店长密码。
     * @param shop 商铺编号
     * @param id 店长编号
     * @return 不可缓存的新密码
     */
    @PostMapping("/{shop}/owners/{id}/reset-password")
    public ResponseEntity<Result<EmployeeCreatedVO>> resetOwner(@PathVariable long shop, @PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.success(new EmployeeCreatedVO(accounts.resetOwner(shop, id))));
    }

    /**
     * 使目标账号的全部现有登录会话失效。
     * @param shop 商铺编号
     * @param id 目标账号编号
     * @return 操作结果
     */
    @PostMapping("/{shop}/owners/{id}/revoke")
    public Result<Void> revoke(@PathVariable long shop, @PathVariable long id) {
        accounts.revoke(shop, id);
        return Result.success();
    }
}
