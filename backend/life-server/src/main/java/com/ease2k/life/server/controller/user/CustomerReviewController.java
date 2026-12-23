package com.ease2k.life.server.controller.user;

import com.ease2k.life.server.OrderReviews;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 点餐顾客通过本人订单查询和发布评价。
 */
@RestController
@RequestMapping("/user/order/{id}/review")
@RequiredArgsConstructor
public class CustomerReviewController {
    private final OrderReviews reviews;

    /**
     * 查询评价与商家回复。
     * @param id 订单主键
     * @return 评价或尚未评价的空对象
     */
    @GetMapping
    public Result<Map<String, Object>> mine(@PathVariable long id) {
        return Result.success(reviews.mine(id));
    }

    /**
     * 仅接受星级和正文，不信任客户端提供的顾客或商家身份。
     * @param id 订单主键
     * @param input 星级与正文
     * @return 评价结果
     */
    @PostMapping
    public Result<Object> publish(@PathVariable long id, @RequestBody OrderReviews.Submission input) {
        return Result.success(reviews.publish(id, input));
    }
}
