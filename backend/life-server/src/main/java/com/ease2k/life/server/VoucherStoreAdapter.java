package com.ease2k.life.server;

import com.ease2k.life.marketing.service.VoucherStore;
import com.ease2k.life.merchant.MerchantCatalogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 商户库只提供实时资格判断，不参与点评写事务。
 */
@Component
@RequiredArgsConstructor
public class VoucherStoreAdapter implements VoucherStore {
    private final MerchantCatalogService merchants;

    /**
     * 打烊不影响已开通门店的到店券。
     * @param shop 门店编号
     * @return 是否已开通
     */
    @Override
    public boolean enabled(long shop) {
        return merchants.enabled(shop);
    }
}
