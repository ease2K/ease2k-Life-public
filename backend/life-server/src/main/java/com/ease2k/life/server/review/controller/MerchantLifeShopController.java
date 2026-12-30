package com.ease2k.life.server.review.controller;

import com.ease2k.life.merchant.MerchantLifeShopService;
import com.ease2k.life.merchant.ReviewCatalogService.Edit;
import com.ease2k.life.merchant.ReviewCatalogService.Profile;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Life 登录用户维护自己创建的店铺，Takeout 申请仍使用独立接口和审核状态。
 */
@RestController
@RequestMapping("/merchant/shops")
@RequiredArgsConstructor
public class MerchantLifeShopController {
    private final MerchantLifeShopService shops;

    /**
     * 读取当前 Life 用户持有的店铺。
     * @return 店铺列表
     */
    @GetMapping
    public ResponseEntity<Result> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.ok(shops.list(UserHolder.getUser().getId())));
    }

    /**
     * 提供商户创建 Life 店铺时可选的点评分类。
     * @return Life 店铺分类
     */
    @GetMapping("/categories")
    public ResponseEntity<Result> categories() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.ok(shops.categories()));
    }

    /**
     * 读取归属当前用户的店铺资料。
     * @param id 店铺编号
     * @return 当前资料快照
     */
    @GetMapping("/{id}")
    public ResponseEntity<Result> profile(@PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.ok(shops.profile(UserHolder.getUser().getId(), id)));
    }

    /**
     * 提交 Life 店铺申请，通过后仍需另行申请 Takeout。
     * @param profile Life 店铺资料
     * @return 待审资料及申请编号
     */
    @PostMapping
    public ResponseEntity<Result> create(@RequestBody Profile profile) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Result.ok(shops.create(UserHolder.getUser().getId(), profile)));
    }

    /**
     * 保存当前用户自有店铺资料，外卖申请与审核状态不在请求字段中。
     * @param id 店铺编号
     * @param edit 原资料快照与修改值
     * @return 保存结果
     */
    @PutMapping("/{id}")
    public ResponseEntity<Result> edit(@PathVariable long id, @RequestBody Edit edit) {
        shops.edit(UserHolder.getUser().getId(), id, edit);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.ok());
    }
}
