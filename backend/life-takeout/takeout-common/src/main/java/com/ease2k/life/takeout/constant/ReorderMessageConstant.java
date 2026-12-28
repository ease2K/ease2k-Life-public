package com.ease2k.life.takeout.constant;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * 复购时区分整单限制和单项不可用原因。
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ReorderMessageConstant {
    public static final String STATUS = "仅已完成或已取消的订单可再来一单";
    public static final String CHANGED = "商品或购物袋已变化，请重新预览";
    public static final String EMPTY = "暂无可加入的商品";
    public static final String SOLD_OUT = "已售罄";
    public static final String SHORT = "库存不足，无法加入原数量";
    public static final String MISSING = "暂时无法确认库存";
}
