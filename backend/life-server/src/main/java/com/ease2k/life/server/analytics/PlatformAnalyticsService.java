package com.ease2k.life.server.analytics;

import com.ease2k.life.server.mapper.OrderAnalyticsMapper;
import com.ease2k.life.server.review.mapper.CommunityAnalyticsMapper;
import com.ease2k.life.server.constant.AnalyticsMessageConstant;
import com.ease2k.life.server.exception.AnalyticsException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 联合运行时分别聚合两库数据，不共享连接或跨库关联用户编号。
 */
@Service
@RequiredArgsConstructor
public class PlatformAnalyticsService {
    private final OrderAnalyticsMapper orders;
    private final CommunityAnalyticsMapper community;

    /**
     * 查询缓存前拒绝非法维度，避免拼接外部任意键。
     * @param kind 排名依据
     * @param page 页号，最多 500 页
     * @param size 每页条数
     * @throws AnalyticsException 非法维度或分页
     */
    public void validateRanking(String kind, int page, int size) {
        if (page < 1 || page > 500 || (size != 10 && size != 20)
                || !Set.of("netFen", "completed", "score", "reviews", "verified", "liked", "discussed",
                "shopPosts", "shopComments").contains(kind)) {
            throw new AnalyticsException(AnalyticsMessageConstant.INVALID);
        }
    }

    /**
     * 只开放已知排序维度，多读一条判断下页。
     * @param r 统计范围
     * @param kind 排名依据
     * @param page 页号，最多 500 页
     * @param size 每页条数
     * @return 当前页及是否有更多记录
     * @throws AnalyticsException 非法排序或分页
     */
    public Map<String, Object> rankings(AnalyticsRange r, String kind, int page, int size) {
        validateRanking(kind, page, size);
        int offset = (page - 1) * size;
        var rows = switch (kind) {
            case "netFen", "completed" -> orders.ranking(r, kind, offset, size + 1);
            case "score", "reviews", "verified", "liked", "discussed", "shopPosts", "shopComments" -> community.ranking(r, kind, offset, size + 1);
            default -> throw new AnalyticsException(AnalyticsMessageConstant.INVALID);
        };
        return Map.of("items", rows.subList(0, Math.min(size, rows.size())), "hasMore", rows.size() > size);
    }

    /**
     * 待办始终反映当前积压。
     * @return 当前各队列数量
     */
    public Map<String, Object> todos() {
        var result = orders.todos();
        result.putAll(community.todos());
        return result;
    }

    /**
     * 同期只查指标，分布与排行榜仅查本期。
     * @param section 分析主题
     * @param r 时间范围
     * @return 指标、趋势及分布
     */
    public Map<String, Object> report(String section, AnalyticsRange r) {
        var result = new LinkedHashMap<String, Object>();
        var current = collect(section, r);
        current.summarize();
        if (section.equals("users")) {
            // 时段内重复活跃不能相加，交易身份也必须分期去重。
            var prior = r.previous();
            countBuyers(r, current.totals);
            countBuyers(prior, current.previous);
        }
        var changes = new LinkedHashMap<String, Object>();
        current.totals.forEach((key, value) -> {
            long base = current.previous.get(key);
            changes.put(key, AnalyticsRange.percent(value - base, base));
        });
        result.put("startDate", r.start().toString());
        result.put("endDate", r.end().toString());
        result.put("generatedAt", LocalDateTime.now(AnalyticsRange.ZONE).withNano(0).toString());
        result.put("granularity", r.days() == 1 ? "HOUR" : "DAY");
        result.put("metrics", current.totals);
        result.put("previous", current.previous);
        result.put("changes", changes);
        result.put("trend", current.trend);
        if (section.equals("overview")) {
            result.put("categories", community.categories(r));
            result.put("top", orders.top(r));
        }
        if (section.equals("content") && current.totals.get("resolved") > 0) {
            result.put("minutes", community.duration(r).get("minutes"));
        }
        if (section.equals("takeout")) {
            var m = current.totals;
            result.put("completion", AnalyticsRange.percent(m.get("completed"), m.get("orders")));
            if (m.get("completed") > 0) {
                result.put("averageFen", java.math.BigDecimal.valueOf(m.get("grossFen"))
                        .divide(java.math.BigDecimal.valueOf(m.get("completed")), 0, java.math.RoundingMode.HALF_UP));
            }
            result.put("hours", orders.hours(r));
        }
        if (section.equals("vouchers")) {
            var c = community.conversion(r);
            result.put("paymentRate", AnalyticsRange.percent(Stats.number(c.get("converted")), current.totals.get("created")));
            result.put("verifyRate", AnalyticsRange.percent(Stats.number(c.get("redeemed")), current.totals.get("paid")));
        }
        if (section.equals("users")) {
            var counts = community.userCounts(r);
            long registered = Stats.number(counts.remove("initial"));
            for (var point : current.trend.values()) {
                registered += point.get("newUsers");
                point.put("registered", registered);
            }
            result.put("snapshot", counts);
        }
        if (section.equals("merchants")) {
            var categories = community.categories(r);
            var snapshot = orders.merchantCounts();
            snapshot.put("shops", categories.stream().mapToLong(row -> Stats.number(row.get("amount"))).sum());
            result.put("snapshot", snapshot);
            result.put("categories", categories);
            result.put("regions", community.regions(r));
            result.put("areas", community.areas(r));
            long approved = current.totals.get("approved");
            result.put("approval", AnalyticsRange.percent(approved, approved + current.totals.get("rejected")));
        }
        return result;
    }

    /**
     * 只查询页面需要的业务域。
     * @param section 分析主题
     * @param r 时间范围
     * @return 本期趋势和上期总计
     * @throws AnalyticsException 未支持的主题
     */
    private Stats collect(String section, AnalyticsRange r) {
        if (section.equals("overview")) {
            var stats = new Stats(r, "newUsers", "approved", "orders", "netFen", "paidFen", "verified",
                    "blogs", "comments", "completed", "canceled", "grossFen", "refundFen");
            stats.add(community.overview(r));
            stats.add(orders.applications(r));
            stats.add(orders.orders(r));
            return stats;
        }
        if (section.equals("merchants")) {
            var stats = new Stats(r, "applied", "approved", "rejected");
            stats.add(orders.applications(r));
            stats.add(orders.reviews(r));
            return stats;
        }
        if (section.equals("users")) {
            var stats = new Stats(r, "newUsers", "follows", "activeUsers");
            stats.add(community.users(r));
            var active = community.active(r);
            stats.add(active.stream().filter(row -> row.get("bucket") != null).toList());
            stats.totals.put("activeUsers", distinctActive(active));
            return stats;
        }
        if (section.equals("takeout")) {
            var stats = new Stats(r, "orders", "completed", "canceled", "grossFen", "refundFen", "netFen");
            stats.add(orders.orders(r));
            return stats;
        }
        if (section.equals("vouchers")) {
            var stats = new Stats(r, "created", "paid", "paidFen", "verified", "verifiedFen", "returned", "returnedFen",
                    "regular", "flash");
            stats.add(community.trades(r));
            stats.add(community.created(r));
            return stats;
        }
        if (section.equals("content")) {
            var stats = new Stats(r, "blogs", "comments", "likes", "follows", "reported", "resolved", "hidden");
            stats.add(community.content(r));
            return stats;
        }
        throw new AnalyticsException(AnalyticsMessageConstant.INVALID);
    }

    /**
     * ROLLUP 返回空时段的整期去重人数。
     * @param rows 活跃统计结果
     * @return 整期人数
     */
    private long distinctActive(List<Map<String, Object>> rows) {
        return rows.stream().filter(row -> row.get("bucket") == null)
                .mapToLong(row -> Stats.number(row.get("activeUsers"))).sum();
    }

    /**
     * 两库各自 DISTINCT 后，仅保留到店券一侧的身份，外卖流只累计差集及访客。
     * @param range 单个统计窗口
     * @param totals 只写入人数，身份不进入响应及缓存
     */
    private void countBuyers(AnalyticsRange range, Map<String, Long> totals) {
        // 点评按编号升序输出，原始数组只在本次窗口内用于二分查重。
        var builder = java.util.stream.LongStream.builder();
        community.buyers(range, row -> builder.add(row.getResultObject()));
        long[] vouchers = builder.build().toArray();
        long[] counts = {vouchers.length, 0};
        orders.buyers(range, row -> {
            var buyer = row.getResultObject();
            if (buyer.guests() > 0) counts[1] += buyer.guests();
            else if (buyer.userId() == null || Arrays.binarySearch(vouchers, buyer.userId()) < 0) counts[0]++;
        });
        totals.put("buyers", counts[0]);
        totals.put("guests", counts[1]);
    }
}
