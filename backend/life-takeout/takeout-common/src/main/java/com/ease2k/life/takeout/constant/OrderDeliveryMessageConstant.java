package com.ease2k.life.takeout.constant;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * 下单时的配送方式与预约时间提示。
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class OrderDeliveryMessageConstant {
    public static final String INVALID_MODE = "请选择立即配送或预约配送";
    public static final String INVALID_TIME = "请选择晚于当前时间的预约配送时间";
}
