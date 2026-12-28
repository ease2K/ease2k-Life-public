package com.ease2k.life.server.mapper;

import java.util.List;
import java.util.Map;

/**
 * 商家库存与菜单使用同一门店范围。
 */
public interface MerchantStockMapper {
    /**
     * 返回全店库存及预警所需的商品名称和售卖状态。
     * @param shop 登录员工所属门店
     * @return 按商品类型和编号区分的库存行
     */
    List<Map<String, Object>> list(long shop);
}
