package com.ease2k.life.takeout.controller.user;

import com.ease2k.life.takeout.entity.ShoppingCart;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.takeout.service.ReorderService;
import com.ease2k.life.takeout.service.ReorderService.Line;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 新版复购只追加已核对的商品，旧客户端保留原接口。
 */
@RestController
@RequestMapping("/user/order/{id}/reorder")
@RequiredArgsConstructor
public class ReorderController {
    private final ReorderService service;

    /**
     * 查询本次可恢复的商品和失效原因。
     * @param id 历史订单编号
     * @return 复购预览
     */
    @PostMapping("/preview")
    public Result<List<Line>> preview(@PathVariable long id) {
        return Result.success(service.preview(id));
    }

    /**
     * 确认添加本次预览中所有可用商品。
     * @param id 历史订单编号
     * @param lines 顾客确认的预览
     * @return 最新购物袋
     */
    @PostMapping("/confirm")
    public Result<List<ShoppingCart>> confirm(@PathVariable long id, @RequestBody List<Line> lines) {
        return Result.success(service.confirm(id, lines));
    }
}
