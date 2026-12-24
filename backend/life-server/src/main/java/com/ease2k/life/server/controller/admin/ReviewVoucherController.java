package com.ease2k.life.server.controller.admin;

import com.ease2k.life.marketing.service.VoucherManagement;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 平台到店券管理，沿用点评目录的平台权限。
 */
@RestController
@RequestMapping("/admin/platform/review-vouchers")
@RequiresAdminPermission(AdminPermission.PLATFORM_SHOPS)
@RequiredArgsConstructor
public class ReviewVoucherController {
    private final VoucherManagement service;

    /**
     * 查询到店普通券或秒杀活动。
     * @param type 券种
     * @param keyword 券名、商铺或编号
     * @param page 页号
     * @return 券列表
     */
    @GetMapping
    public Result<Map<String, Object>> list(@RequestParam int type, @RequestParam(defaultValue = "") String keyword,
                                           @RequestParam(defaultValue = "1") int page) {
        return Result.success(service.campaigns(type, keyword, page));
    }

    /**
     * 发布新券。
     * @param draft 券面和活动条件
     * @return 券编号
     */
    @PostMapping
    public Result<Long> publish(@RequestBody VoucherManagement.Draft draft) {
        return Result.success(service.publish(draft));
    }

    /**
     * 设置普通券是否展示。
     * @param id 券编号
     * @param listed 是否展示
     * @return 处理结果
     */
    @PutMapping("/{id}")
    public Result<Void> visibility(@PathVariable long id, @RequestParam boolean listed) {
        service.visibility(id, listed);
        return Result.success();
    }

    /**
     * 订单明细仅供平台查询，不允许代理缓存。
     * @param id 券编号
     * @param page 页号
     * @return 订单和核销记录
     */
    @GetMapping("/{id}/records")
    public ResponseEntity<Result<Map<String, Object>>> records(@PathVariable long id,
                                                               @RequestParam(defaultValue = "1") int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(service.records(id, page)));
    }
}
