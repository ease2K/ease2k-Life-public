package com.ease2k.life.marketing.service;

/**
 * 联合运行时由商户模块适配门店核销资格。
 */
public interface VoucherStore {
    // 独立点评未装配商户适配器时，所有门店均不可交易。
    VoucherStore DISABLED = shop -> false;

    /**
     * 检查门店是否已开通。
     * @param shop 门店编号
     * @return 是否具备核销能力
     */
    boolean enabled(long shop);
}
