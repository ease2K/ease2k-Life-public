package com.ease2k.life.review.controller;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.marketing.entity.Voucher;
import com.ease2k.life.review.service.VoucherService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;

/**
 * 优惠券管理
 */
@RestController
@RequestMapping("/voucher")
@Tag(name = "优惠券相关接口", description = "普通券和秒杀券的新增与查询")
@Slf4j
public class VoucherController {

    // 优惠券维护与查询服务。
    @Resource
    private VoucherService voucherService;

    /**
     * 新增普通优惠券
     * @param voucher 优惠券信息
     * @return 优惠券 ID
     */
    @PostMapping
    @Operation(summary = "新增普通优惠券", description = "保存普通优惠券并返回优惠券 ID")
    public Result addVoucher(@RequestBody Voucher voucher) {
        log.info("新增普通优惠券");
        voucherService.save(voucher);
        return Result.ok(voucher.getId());
    }

    /**
     * 新增秒杀优惠券
     * @param voucher 包含库存和秒杀时段的优惠券信息
     * @return 优惠券 ID
     */
    @PostMapping("seckill")
    @Operation(summary = "新增秒杀优惠券", description = "同时保存优惠券信息、库存及秒杀时段，返回优惠券 ID")
    public Result addSeckillVoucher(@RequestBody Voucher voucher) {
        log.info("新增秒杀优惠券");
        voucherService.addSeckillVoucher(voucher);
        return Result.ok(voucher.getId());
    }

    /**
     * 查询商铺已上架的优惠券
     * @param shopId 商铺 ID
     * @return 优惠券列表
     */
    @GetMapping("/list/{shopId}")
    @Operation(summary = "查询商铺优惠券", description = "根据商铺 ID 查询已上架的优惠券")
    public Result queryVoucherOfShop(@PathVariable("shopId") Long shopId) {
        log.debug("查询商铺优惠券");
        return voucherService.queryVoucherOfShop(shopId);
    }
}
