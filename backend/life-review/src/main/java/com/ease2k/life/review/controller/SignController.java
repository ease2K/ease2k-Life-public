package com.ease2k.life.review.controller;

import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.service.SignService;
import com.ease2k.life.user.utils.UserHolder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 登录用户的每日签到
 */
@RestController
@RequestMapping("/user/sign")
@Tag(name = "用户相关接口")
@RequiredArgsConstructor
public class SignController {

    // 所有实例统一按北京时间换日，用户和日期均由服务端确定。
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final SignService signService;

    /**
     * 记录当前用户今天的签到
     * @return 首次和重复签到均返回成功
     */
    @PostMapping
    @Operation(summary = "每日签到")
    public Result sign() {
        signService.sign(UserHolder.getUser().getId(), LocalDate.now(ZONE));
        return Result.ok();
    }

    /**
     * 查询截至今天的连续签到天数
     * @return 今天未签时返回零
     */
    @GetMapping("/count")
    @Operation(summary = "查询连续签到天数")
    public Result signCount() {
        return Result.ok(signService.count(UserHolder.getUser().getId(), LocalDate.now(ZONE)));
    }
}
