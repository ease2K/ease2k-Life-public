package com.ease2k.life.common.web;

import java.util.Set;

/**
 * 单体和独立应用共用的接口归属，避免模块迁移后遗漏身份校验或门店隔离。
 */
public final class ControllerPackages {
    public static final String REVIEW = "com.ease2k.life.review.controller";
    public static final String SERVER_REVIEW = "com.ease2k.life.server.review.controller";
    public static final String TAKEOUT = "com.ease2k.life.takeout.controller";
    public static final String SERVER = "com.ease2k.life.server.controller";

    // 只接受声明的控制器包，防止无关模块共用同一套会话。
    public static final Set<String> REVIEW_ENDPOINTS = Set.of(REVIEW, SERVER_REVIEW);
    public static final Set<String> CUSTOMER_ENDPOINTS = Set.of(TAKEOUT + ".user", SERVER + ".user");
    public static final Set<String> ADMIN_ENDPOINTS = Set.of(TAKEOUT + ".admin", SERVER + ".admin");

    /**
     * 仅声明接口包名，无需实例化。
     */
    private ControllerPackages() {
    }
}
