package com.ease2k.life.review.service;

/**
 * 单体提供的外卖商户目录。
 */
public interface MerchantDirectory {
    /**
     * 查询商铺是否开通外卖服务。
     * @param id 点评商铺编号
     * @return 是否已开通
     */
    boolean enabled(long id);

    /**
     * 在指定门店读取营业状态。
     * @param id 门店编号
     * @param reader 本地状态查询
     * @return 实时状态
     */
    TakeoutStatusClient.Status status(long id, java.util.function.Supplier<TakeoutStatusClient.Status> reader);
}
