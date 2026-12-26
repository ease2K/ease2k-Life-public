package com.ease2k.life.server.analytics;

import java.math.BigDecimal;
import java.util.*;
import java.time.format.DateTimeFormatter;

/**
 * 每次查询独享的时间序列，空时段补零，人数等非可加值单独写入。
 */
final class Stats {
    final Map<String, Long> totals = new LinkedHashMap<>();
    // 上期指标只参与环比，无需创建或填充第二条趋势。
    final Map<String, Long> previous = new LinkedHashMap<>();
    final Map<String, Map<String, Long>> trend = new LinkedHashMap<>();

    /**
     * 当天不补未来时间点。
     * @param r 统计窗口
     * @param keys 参与趋势的指标
     */
    Stats(AnalyticsRange r, String... keys) {
        for (String key : keys) totals.put(key, 0L);
        previous.putAll(totals);
        boolean hourly = r.days() == 1;
        for (var t = r.start().atStartOfDay(); t.isBefore(r.until()); t = t.plusHours(hourly ? 1 : 24)) {
            String label = hourly ? t.format(DateTimeFormatter.ofPattern("HH:mm")) : t.toLocalDate().toString();
            trend.put(label, new LinkedHashMap<>(totals));
        }
    }

    /**
     * 数据库返回的定点数必须能无损转为整数。
     * @param value 聚合值
     * @return 数量或分
     */
    static long number(Object value) {
        return new BigDecimal(value.toString()).longValueExact();
    }

    /**
     * 合并事件流水和多列聚合，外卖元转分后再计算净额。
     * @param rows 本期按小时或日期分组，上期按指标汇总
     */
    void add(List<Map<String, Object>> rows) {
        for (var row : rows) {
            // SQL 的 DATE_FORMAT 结果与预填的小时或日期标签按字符串匹配。
            String bucket = row.get("bucket").toString();
            var point = "previous".equals(bucket) ? previous : trend.get(bucket);
            if (row.containsKey("metric")) {
                point.put(row.get("metric").toString(), number(row.get("amount")));
            } else {
                row.forEach((key, value) -> {
                    if (key.endsWith("Yuan")) {
                        point.put(key.replace("Yuan", "Fen"), AnalyticsRange.fen(new BigDecimal(value.toString())));
                    } else if (!key.equals("bucket")) {
                        point.put(key, number(value));
                    }
                });
                if (point.containsKey("grossFen")) point.put("netFen", point.get("grossFen") - point.get("refundFen"));
            }
        }
    }

    /**
     * 各来源全部写完再汇总一次。整段去重人数保留独立查询结果。
     */
    void summarize() {
        totals.replaceAll((key, old) -> key.equals("activeUsers") ? old
                : trend.values().stream().mapToLong(point -> point.get(key)).sum());
    }
}
