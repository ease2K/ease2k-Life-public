package com.ease2k.life.server.review.controller;

import com.ease2k.life.server.OrderReviews;
import com.ease2k.life.review.dto.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 点评店铺页只展示匿名已购评价。
 */
@RestController
@RequiredArgsConstructor
public class ShopReviewController {
    private final OrderReviews reviews;

    /**
     * 查询开通外卖的门店评分和最近评价。
     * @param id 商铺编号
     * @param page 页码
     * @return 匿名评价分页
     */
    @GetMapping("/shop/{id}/order-reviews")
    public Result list(@PathVariable long id, @RequestParam(defaultValue = "1") int page) {
        return Result.ok(reviews.publicPage(id, page));
    }
}
