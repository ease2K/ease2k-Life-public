package com.ease2k.life.review.controller;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.service.ShopLibraryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 登录账号的收藏与浏览历史，公共商铺查询不产生个人记录。
 */
@RestController
@RequestMapping("/shop-library")
@RequiredArgsConstructor
public class ShopLibraryController {
    private final ShopLibraryService service;

    /**
     * 查询收藏列表。
     * @param current 从一开始的页码
     * @return 查询收藏列表结果
     */
    @GetMapping("/favorites")
    public Result favorites(@RequestParam(defaultValue = "1") int current) {
        return Result.ok(service.list(false, current));
    }

    /**
     * 查询收藏状态。
     * @param shop 商铺 ID
     * @return 查询收藏状态结果
     */
    @GetMapping("/favorites/{shop}")
    public Result favorite(@PathVariable long shop) {
        return Result.ok(service.favorite(shop));
    }

    /**
     * 收藏商铺。
     * @param shop 商铺 ID
     * @return 收藏商铺结果
     */
    @PutMapping("/favorites/{shop}")
    public Result save(@PathVariable long shop) {
        service.add(shop, false);
        return Result.ok();
    }

    /**
     * 取消收藏。
     * @param shop 商铺 ID
     * @return 取消收藏结果
     */
    @DeleteMapping("/favorites/{shop}")
    public Result unsave(@PathVariable long shop) {
        service.unsave(shop);
        return Result.ok();
    }

    /**
     * 查询浏览历史。
     * @param current 从一开始的页码
     * @return 查询浏览历史结果
     */
    @GetMapping("/history")
    public Result history(@RequestParam(defaultValue = "1") int current) {
        return Result.ok(service.list(true, current));
    }

    /**
     * 记录一次商铺详情浏览。
     * @param shop 商铺 ID
     * @return 记录一次商铺详情浏览结果
     */
    @PostMapping("/history/{shop}")
    public Result visit(@PathVariable long shop) {
        service.add(shop, true);
        return Result.ok();
    }

    /**
     * 移除单条历史。
     * @param shop 商铺 ID
     * @return 移除单条历史结果
     */
    @DeleteMapping("/history/{shop}")
    public Result forget(@PathVariable long shop) {
        service.forget(shop);
        return Result.ok();
    }

    /**
     * 清空个人浏览历史。
     * @return 清空个人浏览历史结果
     */
    @DeleteMapping("/history")
    public Result clear() {
        service.forget(null);
        return Result.ok();
    }
}
