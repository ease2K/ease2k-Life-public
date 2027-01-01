package com.ease2k.life.review.controller;

import jakarta.servlet.http.HttpServletRequest;
import com.ease2k.life.user.dto.LoginFormDTO;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.user.entity.UserInfo;
import com.ease2k.life.user.service.UserInfoService;
import com.ease2k.life.review.service.UserService;
import com.ease2k.life.review.service.ProfileService;
import org.springframework.web.multipart.MultipartFile;
import com.ease2k.life.user.utils.UserHolder;
import com.ease2k.life.review.service.TakeoutAccess;
import org.springframework.beans.factory.annotation.Autowired;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

/**
 * 用户管理
 */
@RestController
@RequestMapping("/user")
@Tag(name = "用户相关接口", description = "邮箱验证、登录、密码设置与用户信息查询")
@Slf4j
public class UserController {

    // 单体部署提供个人中心的外卖订单入口。
    @Autowired(required = false)
    private TakeoutAccess access;

    // 用户登录与账号管理服务。
    @Resource
    private UserService userService;

    // 用户详细资料查询服务。
    @Resource
    private UserInfoService userInfoService;
    @Resource
    private ProfileService profiles;

    /**
     * 发送邮箱验证码
     * @param email 收件邮箱
     * @param request 用于读取容器解析的来源地址
     * @return 发送结果
     */
    @PostMapping("code")
    @Operation(summary = "发送邮箱验证码", description = "向指定邮箱发送验证码，同一邮箱每分钟最多发送一次")
    public Result sendCode(@RequestParam("email") String email, HttpServletRequest request) {
        log.debug("发送邮箱验证码");
        return userService.sendCode(email, request.getRemoteAddr());
    }

    /**
     * 用户登录
     * @param loginForm 邮箱及验证码或密码
     * @param request 用于读取容器解析的来源地址
     * @return 登录结果
     */
    @PostMapping("/login")
    @Operation(summary = "用户登录", description = "使用邮箱和验证码或密码登录，首次验证码登录可自动注册")
    public Result login(@RequestBody LoginFormDTO loginForm, HttpServletRequest request){
        log.debug("用户登录");
        return userService.login(loginForm, request.getRemoteAddr());
    }

    /**
     * 使用邮箱验证码设置或重置密码
     * @param form 邮箱、验证码及新密码
     * @return 密码设置结果
     */
    @PostMapping("/password")
    @Operation(summary = "设置或重置密码", description = "验证邮箱验证码后更新已有账号的密码")
    public Result setPassword(@RequestBody LoginFormDTO form) {
        log.debug("设置或重置密码");
        return userService.setPassword(form);
    }

    /**
     * 退出当前设备的登录
     * @param token 当前请求的登录令牌
     * @return 退出结果
     */
    @PostMapping("/logout")
    @Operation(summary = "退出登录", description = "注销当前令牌，保留其他设备的登录状态")
    public Result logout(@RequestHeader("authorization") String token){
        log.debug("退出登录");
        return userService.logout(token);
    }

    /**
     * 查询拦截器已加载的当前用户
     * @return 用户基本信息
     */
    @GetMapping("/me")
    @Operation(summary = "查询当前用户", description = "返回当前登录用户的基本信息")
    public Result me(){
        log.debug("查询当前用户");
        var user = profiles.read(UserHolder.getUser().getId());
        if (access != null && access.enabled()) user.setTakeoutOrders(true);
        return Result.ok(user);
    }

    /**
     * 修改登录用户公开资料
     * @param nickName 昵称
     * @param avatar 可选的新头像
     * @return 最新公开资料和外卖权限
     */
    @PostMapping("/profile")
    public Result updateProfile(@RequestParam("nickName") String nickName,
                                @RequestParam(value = "avatar", required = false) MultipartFile avatar) {
        profiles.save(UserHolder.getUser().getId(), nickName, avatar);
        return me();
    }

    /**
     * 查询用户详情
     * @param userId 用户 ID
     * @return 用户详情，无详情记录时返回空数据
     */
    @GetMapping("/info/{id}")
    @Operation(summary = "查询用户详情", description = "根据用户 ID 查询个人资料，无详情记录时返回空数据")
    public Result info(@PathVariable("id") Long userId){
        log.debug("查询用户详情");
        UserInfo info = userInfoService.getById(userId);
        // 没有用户详情记录时，直接返回成功响应。
        if (info == null) {
            return Result.ok();
        }
        info.setCreateTime(null);
        info.setUpdateTime(null);
        return Result.ok(info);
    }
}
