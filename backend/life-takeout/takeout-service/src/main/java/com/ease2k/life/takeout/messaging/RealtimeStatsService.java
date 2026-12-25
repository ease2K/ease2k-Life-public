package com.ease2k.life.takeout.messaging;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.message.MessageEnvelope;
import com.ease2k.life.takeout.vo.RealtimeStatsVO;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.Objects;
import java.time.ZoneId;
import java.util.List;

/**
 * Redis 实时统计通过 Lua 按事件 ID 去重后原子累计。
 */
@Service
@RequiredArgsConstructor
public class RealtimeStatsService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    // 按事件 ID 去重，只有已完成订单计入营业额和商品销量。
    private static final RedisScript<Long> APPLY =
            RedisScript.of(new ClassPathResource("lua/stats/apply-event.lua"), Long.class);
    private final StringRedisTemplate redis;
    private final JsonMapper json;

    /**
     * 按门店和日期分槽，去重集合与指标同时过期。
     * @param day 上海业务日期
     * @return 去重、汇总、销量与商品名键
     */
    private static List<String> keys(java.time.LocalDate day) {
        // 同一家门店同一天共用一个槽，独立版仍读取原键。
        String prefix = "takeout:stats:{" + MerchantScope.key(day) + "}:";
        return List.of(prefix + "events", prefix + "daily", prefix + "items", prefix + "names");
    }

    /**
     * 按上海事件日期归集，只有完成订单才计入营业额和销量。
     */
    public void apply(MessageEnvelope event) {
        String counter = switch (event.messageType()) {
            case "ORDER_CREATED" -> "createdOrders";
            case "ORDER_COMPLETED" -> "completedOrders";
            case "ORDER_CANCELLED", "ORDER_REJECTED" -> "cancelledOrders";
            default -> null;
        };
        if (counter == null) return;
        var day = event.occurredAt().atZone(ZONE).toLocalDate();
        long expiry = day.plusDays(8).atStartOfDay(ZONE).toEpochSecond();
        if (expiry <= java.time.Instant.now().getEpochSecond()) return;
        Object items = event.payload().getOrDefault("items", List.of());
        redis.execute(APPLY, keys(day), event.eventId(), String.valueOf(event.payload().get("amountFen")),
                json.writeValueAsString(items), counter, Long.toString(expiry));
    }

    /**
     * 商品名独立保存，改名后仍按同一 SKU 排名。
     */
    public RealtimeStatsVO today() {
        var day = java.time.LocalDate.now(ZONE);
        var keys = keys(day);
        var values = redis.opsForHash().entries(keys.get(1));
        var rankings = redis.opsForZSet().reverseRangeWithScores(keys.get(2), 0, 9);
        var items = new java.util.ArrayList<RealtimeStatsVO.SalesItem>();
        if (rankings != null && !rankings.isEmpty()) {
            var names = redis.<String, String>opsForHash().multiGet(keys.get(3),
                    rankings.stream().map(row -> Objects.requireNonNull(row.getValue())).toList());
            for (var row : rankings) {
                items.add(new RealtimeStatsVO.SalesItem(row.getValue(), names.get(items.size()),
                        Objects.requireNonNull(row.getScore()).longValue()));
            }
        }
        return RealtimeStatsVO.from(day, values, items);
    }
}
