package com.ease2k.life.review.controller;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.service.UvService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * 公开的每日访客统计，登录前后使用相同的浏览器标识
 */
@RestController
@RequestMapping("/uv")
@Tag(name = "访客统计")
@RequiredArgsConstructor
public class UvController {
    private final UvService service;

    /**
     * 记录一次页面访问
     * @param id 商铺 ID，省略路径时统计全站
     * @param visitor 浏览器生成的随机标识
     * @return 当日访客估算值
     */
    @PostMapping({"", "/shop/{id}"})
    public Result visit(@PathVariable(value = "id", required = false) Long id,
                        @RequestHeader("X-Visitor-Id") UUID visitor) {
        return Result.ok(service.today(id, visitor));
    }

    /**
     * 查询统计值，不计入查询者
     * @param id 商铺 ID，省略路径时查询全站
     * @return 当日访客估算值
     */
    @GetMapping({"", "/shop/{id}"})
    public Result count(@PathVariable(value = "id", required = false) Long id) {
        return Result.ok(service.today(id, null));
    }
}
