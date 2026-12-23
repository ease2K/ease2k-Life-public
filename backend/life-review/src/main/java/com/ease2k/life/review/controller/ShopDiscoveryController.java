package com.ease2k.life.review.controller;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.service.ShopDiscoveryService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 独立检索与推荐入口，保留原名称、分类和附近查询契约。
 */
@RestController
@RequestMapping("/shop/of")
@RequiredArgsConstructor
public class ShopDiscoveryController {
    private final ShopDiscoveryService discovery;

    /**
     * 手动选城可以使用平台新录入的城市。
     * @return 有商铺的城市列表
     */
    @GetMapping("/cities")
    public Result cities() {
        return Result.ok(discovery.cities());
    }

    /**
     * 多关键词筛选商铺。
     * @param q 关键词短语
     * @param city 城市
     * @param typeId 分类编号，零表示全部
     * @param budget 人均上限，零表示不限
     * @param sort 综合、评分、销量或价格排序
     * @param current 页码
     * @return 搜索结果
     */
    @GetMapping("/search")
    public Result search(@RequestParam(defaultValue = "") String q, @RequestParam(required = false) String city,
                         @RequestParam(defaultValue = "0") long typeId, @RequestParam(defaultValue = "0") int budget,
                         @RequestParam(defaultValue = "RELEVANCE") String sort,
                         @RequestParam(defaultValue = "1") int current) {
        return Result.ok(discovery.search(q, city, typeId, budget, sort, current));
    }

    /**
     * 推荐结果不允许代理或浏览器跨会话复用。
     * @param city 城市
     * @param personal 是否使用个人偏好
     * @param response 禁止缓存的响应
     * @return 首页推荐
     */
    @GetMapping("/recommendations")
    public Result recommendations(@RequestParam(required = false) String city,
                                  @RequestParam(defaultValue = "true") boolean personal, HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
        return Result.ok(discovery.recommendations(city, personal));
    }
}
