package com.ease2k.life.server;

import com.ease2k.life.server.constant.CheckoutMessageConstant;
import com.ease2k.life.server.exception.CheckoutException;
import java.time.LocalTime;
import java.util.Arrays;

/**
 * 按北京时间判断营业区间，起送门槛只比较商品小计。
 * @param version 配置版本
 * @param minimum 起送价，分
 * @param delivery 配送费，分
 * @param packing 每份打包费，整数元
 * @param opens 每日开始时间
 * @param closes 每日结束时间
 * @param districts 允许配送的区县编码，空串为不限
 */
public record StoreRules(Long version, Integer minimum, Integer delivery, Integer packing,
                         String opens, String closes, String districts) {
    public static final StoreRules DEFAULT = new StoreRules(0L, 0, 600, 1, "00:00", "00:00", "");
    private static final String TIME = "(?:[01][0-9]|2[0-3]):[0-5][0-9]";

    /**
     * 限制费用与区域列表长度，禁止缺失字段被解释为免费或不限区域。
     * @throws CheckoutException 配置越界或格式不完整
     */
    public void validate() {
        if (version == null || version < 0 || minimum == null || minimum < 0 || minimum > 999999
                || delivery == null || delivery < 0 || delivery > 99999
                || packing == null || packing < 0 || packing > 99
                || opens == null || !opens.matches(TIME) || closes == null || !closes.matches(TIME)
                || districts == null || !districts.matches("(?:[0-9]{6}(?:,[0-9]{6}){0,14})?")) {
            throw new CheckoutException(CheckoutMessageConstant.INVALID);
        }
    }

    /**
     * 每天左闭右开，起止相同全天营业，跨日区间在午夜两端放行。
     * @param time 北京时间
     * @return 是否在营业时间内
     */
    public boolean includes(LocalTime time) {
        var start = LocalTime.parse(opens);
        var end = LocalTime.parse(closes);
        return start.isBefore(end) ? !time.isBefore(start) && time.isBefore(end)
                : !time.isBefore(start) || time.isBefore(end);
    }

    /**
     * 使用本人的已保存地址校验区县，未配置范围时兼容旧地址。
     * @param district 地址区县编码
     * @return 是否允许配送
     */
    public boolean delivers(String district) {
        return districts.isEmpty() || Arrays.asList(districts.split(",")).contains(district);
    }
}
