package com.ease2k.life.marketing.service.impl;

import com.ease2k.life.review.Ease2kReviewApplication;
import com.ease2k.life.marketing.service.*;
import com.ease2k.life.marketing.exception.VoucherPaymentException;

import com.ease2k.life.marketing.mapper.VoucherOrderMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.*;

/**
 * 在独立的 MySQL 和 Redis 实例上验证到店券交易
 */
@Tag("review-db")
@EnabledIfSystemProperty(named = "sale.test.port", matches = "[0-9]+")
@Tag("redis")
@EnabledIfSystemProperty(named = "cache.test.port", matches = "[0-9]+")
@AutoConfigureMockMvc
@SpringBootTest(classes = Ease2kReviewApplication.class, properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:${sale.test.port}/review_sale_test?serverTimezone=UTC",
        "spring.datasource.username=root", "spring.datasource.password=",
        "spring.data.redis.host=127.0.0.1", "spring.data.redis.port=${cache.test.port}", "spring.data.redis.password=",
        "review.trade.jobs=false", "review.seckill.consumer=false", "review.email-hmac-secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "logging.level.com.ease2k.life.review=INFO"
})
@org.springframework.context.annotation.Import(SeckillIntegrationTest.Stores.class)
class VoucherTradeIntegrationTest {
    @Autowired VoucherTradeService trade;
    @Autowired VoucherPaymentService payments;
    @Autowired JdbcTemplate sql;
    @Autowired VoucherOrderMapper mapper;

    /**
     * 验证重复支付不重复记账、越权取消失败、超时后拒付并只取消一次。
     */
    @Test
    void paymentAndTimeout() {
        long id = Long.parseLong(trade.buy(501, 1));
        payments.pay(id, 501);
        payments.pay(id, 501);
        assertThat(payments.detail(id, 501)).containsKey("expireTime");
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM tb_voucher_order_log WHERE order_id=?", Integer.class,id)).isEqualTo(2);
        long late = Long.parseLong(trade.buy(502, 1));
        assertThatThrownBy(() -> payments.cancel(late, 501L)).isInstanceOf(VoucherPaymentException.class);
        sql.update("UPDATE tb_voucher_order SET pay_deadline=NOW() WHERE id=?", late);
        assertThatThrownBy(() -> payments.pay(late, 502)).isInstanceOf(VoucherPaymentException.class);
        payments.cancel(late, null);
        payments.cancel(late, null);
        assertThat(mapper.tradeState(late,502)).isEqualTo(4);
    }

    @Autowired VoucherRefundService refunds;
    @Autowired VoucherStockCompensationService stock;
    @Autowired SeckillQueue queue;
    @Autowired org.springframework.data.redis.core.StringRedisTemplate redis;

    /**
     * 模拟退款申请后进程中断，验证恢复和重复处理只记一笔退款。
     */
    @Test
    void refundRecovery() {
        long id = Long.parseLong(trade.buy(503, 1));
        payments.pay(id, 503);
        sql.update("UPDATE tb_voucher_order SET expire_time=NOW() WHERE id=?", id);
        assertThat(mapper.refundBatch(false)).contains(id);
        refunds.request(id, null);
        assertThat(mapper.refundBatch(true)).contains(id);
        refunds.complete(id);
        refunds.complete(id);
        assertThat(mapper.tradeState(id,503)).isEqualTo(6);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM tb_voucher_order_log WHERE order_id=?", Integer.class,id)).isEqualTo(4);
    }

    /**
     * 模拟缓存先于补偿恢复，重复失效后只能卖出数据库剩余的一张。
     */
    @Test
    void replayRelease() {
        sql.update("INSERT INTO tb_voucher(id,shop_id,title,pay_value,actual_value,type) VALUES(810,1,'回补',1,2,1)");
        sql.update("INSERT INTO tb_seckill_voucher(voucher_id,stock,begin_time,end_time) VALUES(810,0,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY)");
        mapper.createTrade(811,504,810,1,null);
        payments.cancel(811,504L);
        payments.cancel(811,504L);
        assertThat(mapper.findStock(810L)).isOne();
        long event = mapper.pendingReleases().getFirst();
        queue.release(810);
        stock.deliver(event);
        stock.deliver(event);
        queue.reserve(505L,810L);
        assertThat(queue.release(810)).isFalse();
        assertThatThrownBy(() -> queue.reserve(506L,810L)).hasMessage("优惠券已售罄");
        assertThat(mapper.pendingReleases()).doesNotContain(event);
    }

    @Autowired VoucherVerificationService verification;

    /**
     * 模拟跨店尝试、过期码和重复提交，核对最终员工及订单状态。
     */
    @Test
    void verifyOnce() {
        long id = Long.parseLong(trade.buy(510, 1));
        payments.pay(id,510);
        String code = verification.issue(id,510).get("code").toString();
        assertThat(code).matches("[0-9]{10}");
        assertThatThrownBy(() -> verification.preview(code,2,9)).hasMessageContaining("核销码");
        assertThat(verification.preview(code,1,9)).containsEntry("id",Long.toString(id));
        redis.delete("voucher:{verify}:code:" + code);
        assertThatThrownBy(() -> verification.verify(code,id,1,9)).hasMessageContaining("核销码");
        String next = verification.issue(id,510).get("code").toString();
        verification.verify(next,id,1,9);
        assertThatThrownBy(() -> verification.verify(next,id,1,9)).hasMessageContaining("核销码");
        assertThat(mapper.tradeState(id,510)).isEqualTo(3);
        assertThat(sql.queryForObject("SELECT verify_employee_id FROM tb_voucher_order WHERE id=?",Long.class,id)).isEqualTo(9);
    }

    /**
     * 用不同员工模拟 100 次并发确认，避免单人限流掩盖数据库竞争。
     * @throws Exception 并发任务异常
     */
    @Test
    void concurrentTrade() throws Exception {
        long id = Long.parseLong(trade.buy(520, 1));
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(20)) {
            var submitted = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 100; i++) submitted.add(executor.submit(() -> payments.pay(id, 520)));
            for (var task : submitted) task.get();
            String code = verification.issue(id, 520).get("code").toString();
            var winners = new java.util.concurrent.atomic.AtomicInteger();
            submitted.clear();
            for (int i = 0; i < 100; i++) {
                int employee = i + 100;
                submitted.add(executor.submit(() -> {
                    try {
                        verification.verify(code, id, 1, employee);
                        winners.incrementAndGet();
                    } catch (com.ease2k.life.marketing.exception.VoucherVerificationException conflict) {
                        assertThat(conflict.getMessage()).contains("核销码");
                    }
                }));
            }
            for (var task : submitted) task.get();
            assertThat(winners.get()).isOne();
            assertThat(verification.logs(id)).extracting(row -> row.get("action")).containsExactly("CREATE","PAY","VERIFY");
        }
    }

    /**
     * 并发提交两个互斥动作，业务冲突允许失败，数据库异常必须暴露。
     * @param first 第一项操作
     * @param second 第二项操作
     * @throws Exception 后台任务异常
     */
    private void race(Runnable first, Runnable second) throws Exception {
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start = new java.util.concurrent.CountDownLatch(1);
            var tasks = new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
            for (Runnable action : java.util.List.of(first, second)) {
                tasks.add(pool.submit(() -> {
                    start.await();
                    try {
                        action.run();
                        return true;
                    } catch (com.ease2k.life.common.review.exception.BaseException rejected) {
                        return false;
                    }
                }));
            }
            start.countDown();
            assertThat(tasks.getFirst().get()).isNotEqualTo(tasks.getLast().get());
        }
    }

    /**
     * 支付和取消、退款和核销分别竞争同一个状态，只能写一条成功流水。
     * @throws Exception 并发执行异常
     */
    @Test
    void competingActions() throws Exception {
        long first = Long.parseLong(trade.buy(521, 1));
        race(() -> payments.pay(first,521), () -> payments.cancel(first,521L));
        assertThat(mapper.tradeState(first,521)).isIn(2,4);
        assertThat(verification.logs(first)).hasSize(2);
        long second = Long.parseLong(trade.buy(522, 1));
        payments.pay(second,522);
        String code = verification.issue(second,522).get("code").toString();
        race(() -> refunds.request(second,522L), () -> verification.verify(code,second,1,300));
        assertThat(mapper.tradeState(second,522)).isIn(3,5);
        assertThat(verification.logs(second)).hasSize(3);
    }

    /**
     * 构造 Redis 键类型异常，验证事务已提交、失败退避、恢复后可重新投递。
     */
    @Test
    void retryAfterRedisError() {
        sql.update("INSERT INTO tb_voucher(id,shop_id,title,pay_value,actual_value,type) VALUES(820,1,'退款',1,2,1)");
        sql.update("INSERT INTO tb_seckill_voucher(voucher_id,stock,begin_time,end_time) VALUES(820,0,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY)");
        mapper.createTrade(821,530,820,1,null);
        payments.pay(821,530);
        refunds.request(821,530L);
        refunds.complete(821);
        long event = sql.queryForObject("SELECT id FROM tb_voucher_order_outbox WHERE order_id=821",Long.class);
        String key = "review:{seckill}:pending:820";
        redis.opsForValue().set(key,"fault");
        stock.deliver(event);
        assertThat(mapper.findStock(820L)).isOne();
        assertThat(mapper.tradeState(821,530)).isEqualTo(6);
        assertThat(mapper.compensations(0)).anyMatch(row -> "821".equals(row.get("id")) && "PENDING".equals(row.get("status")));
        assertThat(sql.queryForObject("SELECT retry_count FROM tb_voucher_order_outbox WHERE id=?",Integer.class,event)).isOne();
        redis.delete(key);
        sql.update("UPDATE tb_voucher_order_outbox SET next_retry_time=NOW() WHERE id=?",event);
        stock.deliver(event);
        assertThat(sql.queryForObject("SELECT status FROM tb_voucher_order_outbox WHERE id=?",String.class,event)).isEqualTo("DONE");
    }

    /**
     * 模拟两个调度实例扫描同一批超时订单，线上和停缓存阶段均由脚本核验事件终态。
     * @throws Exception 并发处理失败
     */
    @Test
    void concurrentWorkers() throws Exception {
        // 测试库重复运行时分配独立券号，避免依赖 Redis 发号或用户登录。
        long voucher = sql.queryForObject("SELECT COALESCE(MAX(id),0)+1000 FROM tb_voucher", Long.class);
        sql.update("INSERT INTO tb_voucher(id,shop_id,title,pay_value,actual_value,type) VALUES(?,1,'并发关单',1,2,1)",voucher);
        sql.update("""
                INSERT INTO tb_seckill_voucher(voucher_id,stock,begin_time,end_time)
                VALUES(?,0,NOW()-INTERVAL 1 DAY,NOW()+INTERVAL 1 DAY)
                """,voucher);
        mapper.createTrade(voucher,540,voucher,1,null);
        sql.update("UPDATE tb_voucher_order SET pay_deadline=NOW()-INTERVAL 1 SECOND WHERE id=?",voucher);
        var jobs = new VoucherTradeJobs(mapper, payments, refunds, stock);
        var peer = new VoucherTradeJobs(mapper, payments, refunds, stock);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = pool.submit(jobs::closeUnpaid);
            var second = pool.submit(peer::closeUnpaid);
            first.get();
            second.get();
            first = pool.submit(jobs::compensate);
            second = pool.submit(peer::compensate);
            first.get();
            second.get();
        }
        assertThat(mapper.tradeState(voucher,540)).isEqualTo(4);
        assertThat(mapper.findStock(voucher)).isOne();
        assertThat(verification.logs(voucher)).hasSize(1);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM tb_voucher_order_outbox WHERE order_id=?",
                Integer.class,voucher)).isOne();
    }

    /**
     * 同一顾客并发购买普通券，数据库唯一键保护订单和创建流水。
     * @throws Exception 并发任务异常
     */
    @Test
    void concurrentPurchase() throws Exception {
        race(() -> trade.buy(550,1), () -> trade.buy(550,1));
        long id = mapper.findOrderId(550L,1L);
        assertThat(verification.logs(id)).hasSize(1);
        assertThatThrownBy(() -> payments.detail(id,551)).isInstanceOf(com.ease2k.life.marketing.exception.VoucherException.class);
    }
}
