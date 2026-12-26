package com.ease2k.life.server.analytics;

import com.ease2k.life.server.exception.AnalyticsException;
import com.ease2k.life.server.constant.AnalyticsMessageConstant;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.temporal.ChronoUnit;

/**
 * 北京时间自然日窗口。截止时间不包含在查询范围内。
 */
public record AnalyticsRange(LocalDate start, LocalDate end, LocalDateTime until, int days) {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /**
     * 当天只比较相同已过时段，历史周期包含末日全天。
     * @param range 预设周期
     * @param from 自定义开始日
     * @param to 自定义结束日
     * @param now 本次请求的北京时间
     * @return 规范化窗口
     * @throws AnalyticsException 日期无效或越界
     */
    public static AnalyticsRange resolve(String range, String from, String to, LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        try {
            LocalDate end = switch (range) {
                case "CUSTOM" -> LocalDate.parse(to == null ? "" : to);
                case "YESTERDAY" -> today.minusDays(1);
                default -> today;
            };
            LocalDate start = switch (range) {
                case "TODAY", "YESTERDAY" -> end;
                case "LAST_7_DAYS" -> end.minusDays(6);
                case "LAST_30_DAYS" -> end.minusDays(29);
                case "CUSTOM" -> LocalDate.parse(from == null ? "" : from);
                default -> throw new AnalyticsException(AnalyticsMessageConstant.RANGE);
            };
            long days = ChronoUnit.DAYS.between(start, end) + 1;
            if (days < 1 || days > 90 || end.isAfter(today) || start.getYear() < 1001) {
                throw new AnalyticsException(AnalyticsMessageConstant.RANGE);
            }
            return new AnalyticsRange(start, end, end.equals(today) ? now : end.plusDays(1).atStartOfDay(), (int) days);
        } catch (DateTimeException invalid) {
            throw new AnalyticsException(AnalyticsMessageConstant.RANGE);
        }
    }

    /**
     * 对比期保持相同天数和截止时分秒。
     * @return 上一周期
     */
    public AnalyticsRange previous() {
        return new AnalyticsRange(start.minusDays(days), end.minusDays(days), until.minusDays(days), days);
    }

    /**
     * 统一百分比计算，零基数不展示比例。
     * @param value 分子
     * @param base 分母
     * @return 百分数或空
     */
    public static BigDecimal percent(long value, long base) {
        return base == 0 ? null : BigDecimal.valueOf(value).movePointRight(2)
                .divide(BigDecimal.valueOf(base), 2, RoundingMode.HALF_UP);
    }

    /**
     * 外卖金额必须精确到分。
     * @param yuan 数据库金额
     * @return 整数分
     */
    public static long fen(BigDecimal yuan) {
        return yuan.movePointRight(2).longValueExact();
    }
}
