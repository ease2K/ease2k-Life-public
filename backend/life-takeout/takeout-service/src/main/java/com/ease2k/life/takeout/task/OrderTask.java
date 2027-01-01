package com.ease2k.life.takeout.task;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.service.OrderService;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Slf4j
@RequiredArgsConstructor
public class OrderTask {

    private final OrderService orderService;

    // 独立部署按原逻辑执行，单体为每家店单独开启订单事务。
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private java.util.function.Supplier<java.util.List<Long>> scheduledMerchants;

    /**
     * 定时任务进入业务服务以前绑定门店，避免关店处理其他商铺的订单。
     * @param action 单店订单补偿
     * @return 处理的订单总数
     */
    private int runForShops(java.util.function.Supplier<Integer> action) {
        if (scheduledMerchants == null) return action.get();
        int count = 0;
        for (Long shop : scheduledMerchants.get()) {
            try {
                count += MerchantScope.within(shop, action);
            } catch (RuntimeException failure) {
                log.error("门店订单补偿失败，商铺编号 {}", shop, failure);
            }
        }
        return count;
    }

    /**
     * 取消超时未支付订单
     */
    @Scheduled(cron = "*/30 * * * * ?", zone = "Asia/Shanghai")
    public void processTimeoutOrder() {
        // 补偿延迟任务遗漏，启用 Kafka 时逐笔记录取消事件。
        // 每批通过事务代理重新进入，释放上一批库存锁后再锁下一批订单。
        runForShops(() -> {
            int total = 0;
            int count;
            do {
                count = orderService.cancelOverdueUnpaidOrders();
                total += count;
            } while (count == OrderService.TIMEOUT_BATCH_SIZE);
            return total;
        });
    }

    /**
     * 每日凌晨自动完成超时配送订单
     */
    @Scheduled(cron = "0 0 3 * * ?", zone = "Asia/Shanghai")
    public void processOverdueDeliveryOrders() {
        int completed = runForShops(orderService::completeOverdueDeliveryOrders);
        log.info("凌晨自动完成订单 {} 笔", completed);
    }
}
