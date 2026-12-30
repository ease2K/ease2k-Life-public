package com.ease2k.life.server.review.controller;

import com.ease2k.life.common.page.PageRequest;
import com.ease2k.life.merchant.MerchantApplicationService;
import com.ease2k.life.merchant.MerchantBusinessAccess;
import com.ease2k.life.merchant.MerchantLifeShopService;
import com.ease2k.life.merchant.MerchantRegistrationService;
import com.ease2k.life.merchant.ReviewCatalogService.Edit;
import com.ease2k.life.merchant.ReviewCatalogService.Profile;
import com.ease2k.life.review.controller.UploadController;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.server.review.MerchantSessions;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * 点评商家独立注册与自助管理，受保护操作仅接受拦截器绑定的账号。
 */
@RestController
@RequestMapping("/merchant-api")
@RequiredArgsConstructor
public class MerchantRegistrationController {
    private final MerchantSessions sessions;
    private final MerchantBusinessAccess business;
    private final MerchantRegistrationService merchants;
    private final MerchantLifeShopService shops;
    private final MerchantApplicationService applications;
    private final UploadController uploads;

    /**
     * 仅用于账号注册和登录，避免凭据出现在对象日志。
     * @param username 商家账号
     * @param password 自设密码
     * @param phone 注册联系电话
     */
    public record Credentials(String username, String password, String phone) {
        /**
         * 不输出个人资料与密码。
         * @return 脱敏占位
         */
        @Override
        public String toString() {
            return "Credentials[****]";
        }
    }

    /**
     * 注册完成后可立即提交资料，也可稍后登录继续。
     * @param input 账号资料
     * @param request 登录或注册请求
     * @return 独立商家会话
     */
    @PostMapping({"/register", "/login"})
    public ResponseEntity<Result> authenticate(@RequestBody Credentials input, HttpServletRequest request) {
        String token = sessions.authenticate(input.username(), input.password(), input.phone(),
                request.getRequestURI().endsWith("/register"), request.getRemoteAddr());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.ok(token));
    }

    /**
     * 以当前商家身份进入外卖经营，无需单独的店长密码。
     * @param merchantAccount 已认证账号
     * @param token 当前会话令牌
     * @param request 请求来源
     * @return 外卖经营会话
     */
    @PostMapping("/enter")
    public Result enter(@RequestAttribute long merchantAccount, @RequestHeader("X-Merchant-Token") String token,
                        HttpServletRequest request) {
        return Result.ok(sessions.enter(merchantAccount, token, request.getRemoteAddr()));
    }

    /**
     * 注销当前会话。
     * @param merchantAccount 已认证账号
     * @param token 商家令牌
     * @return 注销结果
     */
    @PostMapping("/logout")
    public Result logout(@RequestAttribute long merchantAccount, @RequestHeader("X-Merchant-Token") String token) {
        sessions.logout(merchantAccount, token);
        return Result.ok();
    }

    /**
     * 读取审核进度和店铺快照。
     * @param merchantAccount 已认证账号
     * @return 当前商家的工作区
     */
    @GetMapping("/me")
    public Result me(@RequestAttribute long merchantAccount) {
        return Result.ok(merchants.workspace(merchantAccount));
    }

    /**
     * 与点评端共用分类目录。
     * @return 可选分类
     */
    @GetMapping("/categories")
    public Result categories() {
        return Result.ok(shops.categories());
    }

    /**
     * 沿用点评图片大小、扩展名及路径规则。
     * @param merchantAccount 已认证账号
     * @param file 店铺照片
     * @return 站内图片路径
     */
    @PostMapping("/upload")
    public Result upload(@RequestAttribute long merchantAccount, @RequestParam MultipartFile file) {
        sessions.limit("upload:" + merchantAccount, 30);
        return Result.ok("/imgs" + uploads.uploadImage(file).getData());
    }

    /**
     * 每次重提保留原驳回记录。
     * @param merchantAccount 已认证账号
     * @param profile 申请快照
     * @return 提交结果
     */
    @PostMapping("/submit")
    public Result submit(@RequestAttribute long merchantAccount, @RequestBody Profile profile) {
        merchants.submit(merchantAccount, profile);
        return Result.ok();
    }

    /**
     * 修改已通过审核的店铺。
     * @param merchantAccount 已认证账号
     * @param edit 原值与新值
     * @return 修改结果
     */
    @PutMapping("/profile")
    public Result edit(@RequestAttribute long merchantAccount, @RequestBody Edit edit) {
        merchants.edit(merchantAccount, edit);
        return Result.ok();
    }

    /**
     * 正数申请人保留给顾客，负数对应独立商家，防止不同身份读取对方的申请。
     * @param merchantAccount 已认证账号
     * @param form 联系人与经营说明
     * @return 外卖申请结果
     */
    @PostMapping("/takeout")
    public Result apply(@RequestAttribute long merchantAccount, @RequestBody MerchantApplicationService.Form form) {
        applications.apply(-merchantAccount, merchants.approved(merchantAccount), form);
        return Result.ok();
    }

    /**
     * 仅查当前商家自己提交的外卖申请。
     * @param merchantAccount 已认证账号
     * @return 最近十次申请与服务状态
     */
    @GetMapping("/takeout")
    public Result takeout(@RequestAttribute long merchantAccount) {
        var owner = business.identity(merchantAccount);
        var status = new java.util.HashMap<>(applications.mine(-merchantAccount, owner.shop(), new PageRequest(1, 10)));
        status.put("linked", business.linked(owner));
        return Result.ok(status);
    }
}
