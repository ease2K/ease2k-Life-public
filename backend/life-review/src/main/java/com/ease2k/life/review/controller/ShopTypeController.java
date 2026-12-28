package com.ease2k.life.review.controller;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.cache.CacheClient;
import com.ease2k.life.merchant.entity.ShopType;
import com.ease2k.life.merchant.service.ShopTypeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.annotation.Resource;
import java.util.List;

/**
 * 商铺类型管理
 */
@RestController
@RequestMapping("/shop-type")
@Tag(name = "商铺类型相关接口", description = "商铺类型查询")
@Slf4j
public class ShopTypeController {
    // 商铺类型查询服务。
    @Resource
    private ShopTypeService typeService;
    @Resource
    private CacheClient cache;

    /**
     * 按排序值升序查询商铺类型
     * @return 商铺类型列表
     */
    @GetMapping("list")
    @Operation(summary = "查询商铺类型", description = "按排序值从小到大返回商铺类型列表")
    public Result queryTypeList() {
        log.debug("查询商铺类型");
        List<ShopType> typeList = cache.types(() -> typeService
                .query().orderByAsc("sort", "id").list());
        return Result.ok(typeList);
    }
}
