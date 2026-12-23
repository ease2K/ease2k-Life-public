package com.ease2k.life.merchant;

/**
 * 在原有岗位权限校验后，进一步限制平台与门店的访问范围。
 */
public enum MerchantAccess {
    // 强制改密期间只允许查询本人权限、改密和退出。
    SELF,
    // 员工及审计接口仍需各自的岗位权限。
    SHARED,
    PLATFORM,
    STORE;

    /**
     * 平台身份没有可用于门店业务的上下文。
     * @param platform 是否为平台账号
     * @param mustChange 是否处于强制改密阶段
     * @return 是否允许进入后续门店校验或平台接口
     */
    public boolean allows(boolean platform, boolean mustChange) {
        if (mustChange) return this == SELF;
        return platform ? this != STORE : this != PLATFORM;
    }
}
