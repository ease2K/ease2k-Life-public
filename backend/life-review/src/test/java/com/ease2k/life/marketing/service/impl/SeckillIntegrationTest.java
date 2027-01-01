package com.ease2k.life.marketing.service.impl;

import com.ease2k.life.review.Ease2kReviewApplication;

import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.marketing.entity.Voucher;
import com.ease2k.life.marketing.exception.VoucherException;
import com.ease2k.life.marketing.mapper.VoucherOrderMapper;
import com.ease2k.life.review.service.VoucherOrderService;
import com.ease2k.life.review.service.VoucherService;
import com.ease2k.life.user.utils.UserHolder;
import org.junit.jupiter.api.*;
import org.redisson.api.RedissonClient;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.springframework.data.redis.connection.stream.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;

import static com.ease2k.life.marketing.constant.VoucherMessageConstant.*;
import static com.ease2k.life.marketing.service.impl.SeckillQueue.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/**
 * 在独立的 MySQL 和 Redis 实例上手动驱动秒杀消费者，验证下单与消息恢复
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
        "review.seckill.consumer=false", "review.email-hmac-secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "logging.level.com.ease2k.life.review=INFO"
})
@org.springframework.context.annotation.Import(SeckillIntegrationTest.Stores.class)
class SeckillIntegrationTest {
    /**
     * 独立测试库没有商户库，模拟 1 号门店已开通。
     */
    static class Stores {
        /**
         * 仅允许测试门店受理订单。
         * @return 核销资格
         */
        @org.springframework.context.annotation.Bean
        com.ease2k.life.marketing.service.VoucherStore testStore() {
            return shop -> shop == 1;
        }
    }

    @Autowired RedissonClient locks;
    @Autowired MockMvc mvc;
    @Autowired SeckillQueue queue;
    @Autowired VoucherService vouchers;
    @Autowired VoucherOrderService orders;
    @Autowired VoucherOrderMapper mapper;
    @Autowired TransactionTemplate tx;
    @Autowired StringRedisTemplate redis;
    @Autowired JdbcTemplate sql;
    // 手动触发轮询，控制消息读取、重投和接管的时机。
    SeckillConsumer worker;

    /**
     * 创建消费者并手动轮询一次，确保消费组已建立
     */
    @BeforeEach
    void prepare() {
        worker = new SeckillConsumer(redis, tx, mapper, queue, locks);
        worker.poll();
    }

    /**
     * 清除当前线程的用户信息，避免影响后续测试
     */
    @AfterEach
    void clearUser() {
        UserHolder.removeUser();
    }

    /**
     * 创建独立的秒杀活动
     * @param stock 初始库存，单位为张
     * @param begin 开始时间相对当前时间的分钟数
     * @param end 结束时间相对当前时间的分钟数
     * @return 新建的优惠券 ID
     */
    private Long sale(int stock, int begin, int end) {
        var now = LocalDateTime.now(ZONE);
        Voucher v = new Voucher().setTitle("测试券").setStock(stock).setShopId(1L)
                .setBeginTime(now.plusMinutes(begin)).setEndTime(now.plusMinutes(end))
                .setPayValue(100L).setActualValue(200L);
        vouchers.addSeckillVoucher(v);
        return v.getId();
    }

    /**
     * 等待 Redis 确认消费者已阻塞，再投递订单，验证同一次读取即可完成落库
     * @throws Exception 消费线程执行失败、等待超时或被中断时抛出
     */
    @Test
    void newOrderWakesBlockedConsumer() throws Exception {
        Long voucher = sale(1, -1, 5);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var reading = pool.submit(worker::poll);
            org.awaitility.Awaitility.await().pollInterval(Duration.ofMillis(20))
                    .atMost(Duration.ofSeconds(2)).until(() -> redis.getClientList().stream()
                            .anyMatch(client -> "xreadgroup".equalsIgnoreCase(client.getLastCommand())
                                    && client.getFlags().contains("b")));
            String id = queue.reserve(7L, voucher);
            reading.get(5, TimeUnit.SECONDS);
            assertThat(queue.state(7L, Long.valueOf(id))).isEqualTo("SUCCESS");
            assertThat(mapper.findOrderId(7L, voucher)).isEqualTo(Long.valueOf(id));
        }
    }

    /**
     * 模拟 20 名用户并发提交 80 次请求，核对 8 张券的成交用户、订单号和剩余库存
     * @throws Exception 等待并发任务时中断、超时或任务执行失败
     */
    @Test
    void concurrent() throws Exception {
        Long v = sale(8, -1, 5);
        Set<String> accepted = ConcurrentHashMap.newKeySet();
        try (var pool = Executors.newFixedThreadPool(16)) {
            List<Future<?>> tasks = new ArrayList<>();
            for (long i = 0; i < 80; i++) {
                long user = i % 20 + 1;
                tasks.add(pool.submit(() -> {
                    try {
                        assertThat(accepted.add(queue.reserve(user, v))).isTrue();
                    } catch (VoucherException e) {
                        assertThat(e.getMessage()).isIn(SOLD_OUT, DUPLICATE);
                    }
                }));
            }
            for (var task : tasks) task.get(20, TimeUnit.SECONDS);
        }
        assertThat(accepted).hasSize(8);
        worker.poll();
        assertThat(mapper.findStock(v)).isZero();
        assertThat(sql.queryForList("SELECT id FROM tb_voucher_order WHERE voucher_id=?", String.class, v))
                .containsExactlyInAnyOrderElementsOf(accepted);
        assertThat(sql.queryForObject("SELECT COUNT(DISTINCT user_id) FROM tb_voucher_order WHERE voucher_id=?",
                Integer.class, v)).isEqualTo(8);
    }

    /**
     * 验证未开始、已结束的活动拒绝抢购，数据库库存耗尽时不创建订单
     */
    @Test
    void boundaries() {
        Long early = sale(1, 1, 2);
        Long ended = sale(1, -2, -1);
        assertThatThrownBy(() -> queue.reserve(1L, early)).isInstanceOf(VoucherException.class).hasMessage(EARLY);
        assertThatThrownBy(() -> queue.reserve(1L, ended)).hasMessage(ENDED);
        Long v = sale(1, -1, 5);
        String id = queue.reserve(1L, v);
        sql.update("UPDATE tb_seckill_voucher SET stock=0 WHERE voucher_id=?", v);
        worker.poll();
        assertThat(queue.state(1L, Long.valueOf(id))).isEqualTo("SOLD_OUT");
        assertThat(mapper.selectById(id)).isNull();
    }

    /**
     * 以指定消费者读取一条新消息，保留未确认状态供重放与接管测试使用。
     * @param name 消费者名称
     * @return 订单消息
     */
    private MapRecord<String, String, String> readOne(String name) {
        // Spring Data 的泛型可变参数只传入一个字符串流偏移量。
        @SuppressWarnings("unchecked")
        var records = redis.<String, String>opsForStream().read(Consumer.from(GROUP, name),
                StreamReadOptions.empty().count(1), StreamOffset.create(SeckillQueue.STREAM, ReadOffset.lastConsumed()));
        return records.getFirst();
    }

    /**
     * 手动重复消费同一条消息，验证库存只扣一次、限购生效且其他用户无法查询订单
     */
    @Test
    void replay() {
        Long v = sale(2, -1, 5);
        UserDTO user = new UserDTO();
        user.setId(v);
        UserHolder.saveUser(user);
        String id = (String) orders.seckill(v).getData();
        assertThat(queue.state(v, Long.valueOf(id))).isEqualTo("PENDING");
        // 消费前已有截止时间，活动剩余约五分钟，额外保留一天。
        assertThat(redis.getExpire("review:{seckill}:result:" + v + ":" + id)).isBetween(86400L, 86701L);
        assertThatThrownBy(() -> orders.seckill(v)).hasMessage(DUPLICATE);
        var message = readOne("test");
        worker.consume(message);
        worker.consume(message);
        assertThat(mapper.findStock(v)).isOne();
        assertThat(orders.result(Long.valueOf(id)).getData()).isEqualTo(Map.of("state", "SUCCESS"));
        assertThat(orders.mine(1).getData().toString()).contains(id);
        var list = (List<?>) vouchers.queryVoucherOfShop(1L).getData();
        assertThat(list).anyMatch(item -> item instanceof Voucher info && info.getId().equals(v) && info.getPurchased());
        user.setId(v + 10000);
        assertThatThrownBy(() -> orders.result(Long.valueOf(id))).hasMessage(NOT_FOUND);
    }

    /**
     * 模拟首次查单后另一消费者已提交，后续扣减、插入和复查均访问真实数据库
     * @param voucher 秒杀券 ID
     * @return 首次查单未命中的消费者
     */
    private SeckillConsumer racingConsumer(Long voucher) {
        var racingMapper = mock(VoucherOrderMapper.class, delegatesTo(mapper));
        doReturn(null).doAnswer(call -> mapper.findOrderId(7L, voucher))
                .when(racingMapper).findOrderId(7L, voucher);
        return new SeckillConsumer(redis, tx, racingMapper, queue, locks);
    }

    /**
     * 模拟同号订单抢到最后一张券后消息重投，扣减零行仍应确认成功并保留购买标记
     */
    @Test
    void replayAfterLastSale() {
        Long v = sale(1, -1, 5);
        String id = queue.reserve(7L, v);
        sql.update("INSERT INTO tb_voucher_order(id, user_id, voucher_id) VALUES (?, 7, ?)", id, v);
        sql.update("UPDATE tb_seckill_voucher SET stock=0 WHERE voucher_id=?", v);
        racingConsumer(v).poll();
        assertThat(queue.state(7L, Long.valueOf(id))).isEqualTo("SUCCESS");
        assertThat(mapper.findStock(v)).isZero();
        assertThatThrownBy(() -> queue.reserve(7L, v)).hasMessage(DUPLICATE);
    }

    /**
     * 模拟异号订单并发写入引发唯一键冲突，验证事务回滚且重投只补偿一次
     */
    @Test
    void duplicateInsertRollsBack() {
        Long v = sale(1, -1, 5);
        String id = queue.reserve(7L, v);
        sql.update("INSERT INTO tb_voucher_order(id, user_id, voucher_id) VALUES (?, 7, ?)", v, v);
        var message = readOne("race");
        racingConsumer(v).consume(message);
        assertThat(queue.state(7L, Long.valueOf(id))).isEqualTo("DUPLICATE");
        worker.consume(message);
        assertThat(mapper.findStock(v)).isOne();
        assertThat(mapper.findOrderId(7L, v)).isEqualTo(v);
        assertThatThrownBy(() -> queue.reserve(7L, v)).hasMessage(DUPLICATE);
        queue.reserve(8L, v);
        assertThatThrownBy(() -> queue.reserve(9L, v)).hasMessage(SOLD_OUT);
        worker.poll();
        assertThat(mapper.findStock(v)).isZero();
    }

    /**
     * 模拟数据库已有订单但 Redis 缺少购买标记，验证退回的库存可供其他用户抢购
     */
    @Test
    void compensation() {
        Long v = sale(1, -1, 5);
        sql.update("INSERT INTO tb_voucher_order(id, user_id, voucher_id) VALUES (?, 7, ?)", v, v);
        String id = queue.reserve(7L, v);
        worker.poll();
        assertThat(queue.state(7L, Long.valueOf(id))).isEqualTo("DUPLICATE");
        assertThatThrownBy(() -> queue.reserve(7L, v)).hasMessage(DUPLICATE);
        String allowed = queue.reserve(8L, v);
        assertThatThrownBy(() -> queue.reserve(9L, v)).hasMessage(SOLD_OUT);
        worker.poll();
        assertThat(mapper.selectById(allowed).getUserId()).isEqualTo(8L);
        assertThat(mapper.findStock(v)).isZero();
    }

    /**
     * 模拟另一线程仍在处理同人同券订单，验证争锁失败不落库、不确认、不补偿
     * @throws Exception 等待消费任务失败、超时或中断时抛出
     */
    @Test
    void contentionLeavesOrderPending() throws Exception {
        Long voucher = sale(1, -1, 5);
        String id = queue.reserve(7L, voucher);
        var stream = redis.<String, String>opsForStream();
        var message = readOne("contended");
        var lock = locks.getLock(SeckillConsumer.lockKey(7L, voucher));
        lock.lock();
        try {
            CompletableFuture.runAsync(() -> worker.consume(message)).get(5, TimeUnit.SECONDS);
            assertThat(lock.isHeldByCurrentThread()).isTrue();
            assertThat(queue.state(7L, Long.valueOf(id))).isEqualTo("PENDING");
            assertThat(stream.pending(SeckillQueue.STREAM, GROUP).getTotalPendingMessages()).isOne();
            assertThat(mapper.findStock(voucher)).isOne();
            assertThat(mapper.selectById(id)).isNull();
            assertThatThrownBy(() -> queue.reserve(8L, voucher)).hasMessage(SOLD_OUT);
        } finally {
            lock.unlock();
        }
        worker.consume(message);
        assertThat(lock.isLocked()).isFalse();
        assertThat(queue.state(7L, Long.valueOf(id))).isEqualTo("SUCCESS");
        assertThat(stream.pending(SeckillQueue.STREAM, GROUP).getTotalPendingMessages()).isZero();
    }

    /**
     * 模拟消费者读取后未确认消息，验证另一消费者能接管并完成下单
     */
    @Test
    void recovery() {
        Long v = sale(1, -1, 5);
        String id = queue.reserve(9L, v);
        var stream = redis.<String, String>opsForStream();
        readOne("offline");
        var replacement = new SeckillConsumer(redis, tx, mapper, queue, locks);
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(18)).untilAsserted(() -> {
            replacement.poll();
            assertThat(queue.state(9L, Long.valueOf(id))).isEqualTo("SUCCESS");
        });
        assertThat(mapper.findStock(v)).isZero();
        assertThat(stream.pending(SeckillQueue.STREAM, GROUP).getTotalPendingMessages()).isZero();
    }

    /**
     * 验证未登录请求受限、券列表公开，以及本人订单号以字符串返回
     * @throws Exception 模拟请求执行或响应解析失败时抛出
     */
    @Test
    void endpoints() throws Exception {
        Long v = sale(1, -1, 5);
        mvc.perform(post("/voucher-order/seckill/" + v)).andExpect(status().isUnauthorized());
        mvc.perform(get("/voucher-order/mine")).andExpect(status().isUnauthorized());
        mvc.perform(get("/voucher-order/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/voucher/list/1")).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));

        UserDTO user = new UserDTO();
        user.setId(v + 20000);
        UserHolder.saveUser(user);
        String body = mvc.perform(post("/voucher-order/seckill/" + v))
                .andExpect(jsonPath("$.data").isString()).andReturn().getResponse().getContentAsString();
        String id = new tools.jackson.databind.ObjectMapper().readTree(body).get("data").asString();
        worker.poll();
        UserHolder.saveUser(user);
        mvc.perform(get("/voucher-order/" + id)).andExpect(jsonPath("$.data.state").value("SUCCESS"));
        // Redis 受理时刻和数据库当前时间可以属于不同的显示时区。
        assertThat(sql.queryForObject("SELECT TIMESTAMPDIFF(SECOND,NOW(),pay_deadline) FROM tb_voucher_order WHERE id=?",
                Integer.class,id)).isBetween(840,900);
        UserHolder.saveUser(user);
        mvc.perform(get("/voucher-order/mine")).andExpect(jsonPath("$.data[0].id").value(id))
                .andExpect(jsonPath("$.data[0].status").value(1));
    }

    /**
     * 验证普通券快照、唯一购买及流水原子写入。
     * @throws Exception 请求失败
     */
    @Test
    void regularPurchase() throws Exception {
        var user = new UserDTO();
        user.setId(95000L);
        UserHolder.saveUser(user);
        mvc.perform(post("/voucher-order/buy/1")).andExpect(jsonPath("$.data").isString());
        UserHolder.saveUser(user);
        mvc.perform(post("/voucher-order/buy/1")).andExpect(jsonPath("$.success").value(false));
        assertThat(sql.queryForObject("""
                SELECT COUNT(*) FROM tb_voucher_order o JOIN tb_voucher_order_log l ON o.id=l.order_id
                WHERE o.user_id=95000 AND o.pay_amount=4750 AND l.action='CREATE'
                AND TIMESTAMPDIFF(MINUTE,o.create_time,o.pay_deadline)=15
                """, Integer.class)).isOne();
    }
}
