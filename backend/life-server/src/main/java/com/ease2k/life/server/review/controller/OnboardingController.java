package com.ease2k.life.server.review.controller;

import com.ease2k.life.merchant.MerchantApplicationService;
import com.ease2k.life.common.page.PageRequest;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 点评登录用户只能提交和查询本人的申请。
 */
@RestController
@RequestMapping("/merchant-applications")
@RequiredArgsConstructor
public class OnboardingController {
    private final MerchantApplicationService applications;

    /**
     * 为已有点评商铺申请开通外卖。
     * @param shop 商铺编号
     * @param form 联系信息与经营说明
     * @return 提交结果
     */
    @PostMapping("/{shop}")
    public Result apply(@PathVariable long shop, @RequestBody MerchantApplicationService.Form form) {
        applications.apply(UserHolder.getUser().getId(), shop, form);
        return Result.ok();
    }

    /**
     * 查询本人申请，禁止浏览器缓存审核意见。
     * @param shop 可选商铺编号
     * @param page 页码
     * @param pageSize 每页条数
     * @return 申请进度和历史
     */
    @GetMapping
    public ResponseEntity<Result> mine(@RequestParam(required = false) Long shop,
                                       @RequestParam(defaultValue = "1") int page,
                                       @RequestParam(defaultValue = "10") int pageSize) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.ok(
                applications.mine(UserHolder.getUser().getId(), shop, new PageRequest(page, pageSize))));
    }
}
