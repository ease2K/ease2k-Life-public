package com.ease2k.life.takeout.controller.admin;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.messaging.MessagingProperties;
import com.ease2k.life.takeout.messaging.RealtimeStatsService;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.takeout.vo.RealtimeStatsVO;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 工作台 Kafka 实时数据接口，与 MySQL 报表分开展示。
 */
@RestController
@RequestMapping("/admin/workspace/realtime")
@RequiresAdminPermission(AdminPermission.REPORTS)
@RequiredArgsConstructor
public class RealtimeStatsController {
    private final RealtimeStatsService stats;
    private final MessagingProperties settings;

    /**
     * 返回 Kafka 开关状态及 Redis 内的当日最终一致快照。
     */
    @GetMapping
    public Result<Snapshot> today() {
        return Result.success(settings.accepts(com.ease2k.life.takeout.message.MessageEnvelope.Destination.KAFKA)
                ? new Snapshot(true, stats.today()) : new Snapshot(false, null));
    }

    public record Snapshot(boolean enabled, RealtimeStatsVO data) {}
}
