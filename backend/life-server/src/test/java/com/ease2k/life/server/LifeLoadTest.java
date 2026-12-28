package com.ease2k.life.server;

import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.marketing.constant.VoucherMessageConstant;
import com.ease2k.life.marketing.entity.Voucher;
import com.ease2k.life.review.service.VoucherService;
import com.ease2k.life.user.utils.EmailHmacUtils;
import com.ease2k.life.review.utils.RedisConstants;
import io.micrometer.core.instrument.MeterRegistry;
import java.net.CookieManager;
import java.net.http.HttpClient;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 仅在脚本创建的空白双库和 Redis 上运行。通过真实 HTTP 和后台秒杀消费者核对最终状态。
 */
@Tag("life-db")
@EnabledIfSystemProperty(named = "life.test.mysql", matches = "[0-9]+")
@EnabledIfSystemProperty(named = "life.test.redis", matches = "[0-9]+")
@Tag("load")
@EnabledIfSystemProperty(named = "life.test.load", matches = "local|redis")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        "spring.profiles.active=${life.test.profiles:dev}",
        "ease2k.messaging.outbox.poll-interval=150",
        "spring.datasource.url=jdbc:mysql://127.0.0.1:${life.test.mysql}/p3_test?serverTimezone=UTC",
        "life.review.jdbc-url=jdbc:mysql://127.0.0.1:${life.test.mysql}/review_sale_test?serverTimezone=UTC",
        "spring.datasource.username=root", "spring.datasource.password=",
        "life.review.username=root", "life.review.password=",
        "spring.data.redis.host=127.0.0.1", "spring.data.redis.port=${life.test.redis}", "spring.data.redis.password=",
        "review.takeout.shop-id=25", "review.takeout.h5-url=http://127.0.0.1:5174/",
        "review.email-hmac-secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "ease2k.jwt.admin-secret-key=integration-only-admin-key-not-for-deployment",
        "ease2k.jwt.user-secret-key=integration-only-user-key-not-for-deployment",
        "review.seckill.consumer=true"
})
@org.springframework.context.annotation.Import(LoadDiagnostics.class)
class LifeLoadTest {
    @Autowired(required = false) LoadDiagnostics diagnostics;
    // 每名顾客独立保存 Cookie，避免并发登录相互覆盖。
    private static final int CLIENTS = 32;
    // 默认单品；大购物袋内每款一份，两个批次复用同一菜单。
    private final int size = Integer.getInteger("life.test.cart-size", 1);
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired StringRedisTemplate redis;
    @Autowired EmailHmacUtils emailHmac;
    @Autowired VoucherService vouchers;
    @Autowired MeterRegistry metrics;

    /**
     * 一次业务请求，业务拒绝必须在场景中逐项验证。
     */
    @FunctionalInterface
    interface Request {
        /**
         * 发起并核对单次请求。
         * @param index 客户端编号
         * @return 业务成功时返回 true
         * @throws Exception 请求或解析失败
         */
        boolean run(int index) throws Exception;
    }

    /**
     * 每个客户端串行请求，等待全部就绪后统一计时，包含响应读取和校验。
     * @param name 场景名称
     * @param repeats 每客户端请求次数
     * @param request 业务请求
     * @return 成功次数
     * @throws Exception 请求、同步或等待超时
     */
    private int batch(String name, int repeats, Request request) throws Exception {
        long[] times = new long[CLIENTS * repeats];
        var gate = new CyclicBarrier(CLIENTS + 1);
        try (var trace = diagnostics == null ? null : diagnostics.start(name, times);
             var pool = Executors.newFixedThreadPool(CLIENTS)) {
            var jobs = IntStream.range(0, CLIENTS).mapToObj(index -> pool.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                int accepted = 0;
                for (int i = 0; i < repeats; i++) {
                    int sample = index * repeats + i;
                    if (diagnostics != null) LoadDiagnostics.SAMPLE.set(sample);
                    long start = System.nanoTime();
                    try {
                        if (request.run(index)) accepted++;
                        times[sample] = System.nanoTime() - start;
                    } finally {
                        if (diagnostics != null) LoadDiagnostics.SAMPLE.remove();
                    }
                }
                return accepted;
            })).toList();
            long start = System.nanoTime();
            gate.await(10, TimeUnit.SECONDS);
            int accepted = 0;
            for (var job : jobs) accepted += job.get(60, TimeUnit.SECONDS);
            double seconds = (System.nanoTime() - start) / 1e9;
            if (trace != null) trace.report();
            Arrays.sort(times);
            System.out.printf("P13 %s n=%d accepted=%d qps=%.1f p95=%.2fms p99=%.2fms%n",
                    name, times.length, accepted, times.length / seconds,
                    times[(int) Math.ceil(times.length * .95) - 1] / 1e6,
                    times[(int) Math.ceil(times.length * .99) - 1] / 1e6);
            return accepted;
        }
    }

    /**
     * 读取缓存组件计数，不包含独立的实时库存查询。
     * @param name 计时器名称
     * @return 累计调用次数
     */
    private long count(String name) {
        return metrics.find(name).timers().stream().mapToLong(io.micrometer.core.instrument.Timer::count).sum();
    }

    /**
     * 同时访问两家门店，核对所有响应的菜品归属和售罄过滤。
     * @param flow 回环客户端
     * @param shop 门店编号
     * @param sold 热干面是否售罄
     * @throws Exception 请求失败
     */
    private void menu(FulfilmentFlow flow, int shop, boolean sold) throws Exception {
        var dishes = flow.call("GET", "/user/menu?shopId=" + shop, "", "", true).required("dishes");
        assertThat(dishes.size()).isEqualTo(shop == 25 ? 2 : sold ? 1 : size + 1);
        var names = new ArrayList<String>();
        for (var dish : dishes) names.add(dish.required("name").asString());
        if (shop == 25) {
            assertThat(names).contains("柠檬茶").doesNotContain("招牌热干面", "鲜豆浆");
        } else if (sold) {
            assertThat(names).containsExactly("鲜豆浆");
        } else {
            var expected = new ArrayList<>(List.of("招牌热干面", "鲜豆浆"));
            for (int i = 1; i < size; i++) expected.add("压测菜" + i);
            assertThat(names).containsExactlyInAnyOrderElementsOf(expected);
        }
    }

    /**
     * 使用独立的测试邮箱登录并准备一份购物袋。
     * @param flow 顾客客户端
     * @param index 顾客序号
     * @return 同一顾客的两端会话和提交参数
     * @throws Exception 准备失败
     */
    private Buyer prepare(FulfilmentFlow flow, int index) throws Exception {
        String email = "load" + index + "@example.com";
        redis.opsForValue().set(RedisConstants.EMAIL_CODE_KEY + emailHmac.digest(email), "123456",
                RedisConstants.EMAIL_CODE_TTL);
        String token = flow.call("POST", "/user/login", "",
                "{\"email\":\"" + email + "\",\"code\":\"123456\"}", true).asString();
        String url = flow.call("POST", "/shop/2/takeout", token, "", true).asString();
        String user = "life:" + url.substring(url.indexOf("?life=") + 6, url.indexOf("&shopId="));
        flow.call("POST", "/user/addressBook?shopId=2", user, """
                {"consignee":"测试","phone":"13800000000","detail":"测试地址","sex":"0"}
                """, true);
        long address = flow.call("GET", "/user/addressBook/list?shopId=2", user, "", true)
                .required(0).required("id").asLong();
        fill(flow, user, index);
        return new Buyer(flow, token, user, """
                {"addressBookId":%d,"tablewareNumber":0,"tablewareStatus":0,"deliveryStatus":1}
                """.formatted(address));
    }

    /**
     * 交替正序和逆序导入购物袋，验证不同加购顺序下的并发扣减。
     * @param flow 客户端
     * @param user 点餐身份
     * @param index 顾客序号
     * @throws Exception 加购失败
     */
    private void fill(FulfilmentFlow flow, String user, int index) throws Exception {
        if (size == 1) {
            flow.call("POST", "/user/shoppingCart/add?shopId=2", user, "{\"dishId\":3}", true);
            return;
        }
        var items = new ArrayList<String>();
        for (int i = 0; i < size; i++) {
            items.add("{\"dishId\":" + (i == 0 ? 3 : 1000 + i) + ",\"quantity\":1}");
        }
        var ordered = index % 2 == 0 ? items : items.reversed();
        var cart = flow.call("POST", "/user/shoppingCart/batch?shopId=2", user,
                "[" + String.join(",", ordered) + "]", true);
        assertThat(cart.size()).isEqualTo(size);
    }

    /**
     * 同一用户的会话只用于本次隔离测试。
     * @param flow 专属客户端
     * @param token 点评令牌
     * @param user 点餐身份
     * @param payload 提交内容
     */
    record Buyer(FulfilmentFlow flow, String token, String user, String payload) {}

    /**
     * 32 人各抢购四次，核对受理编号、异步消费结果和两端库存。
     * @param buyers 已登录顾客
     * @throws Exception 请求失败或消费超时
     */
    private void sale(List<Buyer> buyers) throws Exception {
        var now = LocalDateTime.now(ZoneOffset.ofHours(8));
        var voucher = new Voucher().setTitle("并发测试券").setStock(8).setShopId(2L)
                .setBeginTime(now.minusMinutes(1)).setEndTime(now.plusMinutes(10))
                .setPayValue(100L).setActualValue(200L);
        vouchers.addSeckillVoucher(voucher);
        long id = voucher.getId();
        var winners = new ConcurrentHashMap<Integer, String>();
        int accepted = batch("seckill", 4, index -> {
            var buyer = buyers.get(index);
            var response = buyer.flow.send("POST", "/voucher-order/seckill/" + id, buyer.token, "", "authorization");
            if (!response.required("success").asBoolean()) {
                assertThat(response.required("errorMsg").asString()).isEqualTo(winners.containsKey(index)
                        ? VoucherMessageConstant.DUPLICATE : VoucherMessageConstant.SOLD_OUT);
                return false;
            }
            assertThat(winners.putIfAbsent(index, response.required("data").asString())).isNull();
            return true;
        });
        assertThat(accepted).isEqualTo(8);
        assertThat(winners).hasSize(8);
        // 受理后等待消费者确认，核对每个用户自己的结果，不能仅凭预扣成功判定成交。
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        for (var entry : winners.entrySet()) {
            var buyer = buyers.get(entry.getKey());
            while (true) {
                JsonNode result = buyer.flow.send("GET", "/voucher-order/" + entry.getValue(), buyer.token, "", "authorization");
                assertThat(result.required("success").asBoolean()).isTrue();
                String state = result.required("data").required("state").asString();
                if ("SUCCESS".equals(state)) break;
                assertThat(state).isEqualTo("PENDING");
                assertThat(System.nanoTime()).isLessThan(deadline);
                Thread.sleep(30);
            }
        }
        assertThat(db.queryForList("SELECT id FROM review_sale_test.tb_voucher_order WHERE voucher_id=?", String.class, id))
                .containsExactlyInAnyOrderElementsOf(winners.values());
        assertThat(db.queryForObject("SELECT COUNT(DISTINCT user_id) FROM review_sale_test.tb_voucher_order WHERE voucher_id=?",
                Integer.class, id)).isEqualTo(8);
        assertThat(db.queryForObject("SELECT stock FROM review_sale_test.tb_seckill_voucher WHERE voucher_id=?",
                Integer.class, id)).isZero();
        assertThat(redis.opsForHash().get("review:{seckill}:activity:" + id, "stock")).isEqualTo("0");
    }

    /**
     * 限量十份，核对失败购物袋保留、成功订单预占及重复取消不多退。
     * @param buyers 已加购的顾客
     * @throws Exception 请求失败
     */
    private void orders(List<Buyer> buyers) throws Exception {
        if (diagnostics != null && Boolean.getBoolean("life.test.prime-driver")) {
            // 绕开业务写入和异常翻译，只测驱动首次处理与缺货相同 SQLSTATE 的开销。
            try (var connection = db.getDataSource().getConnection(); var statement = connection.createStatement()) {
                long start = System.nanoTime();
                var error = org.junit.jupiter.api.Assertions.assertThrows(java.sql.SQLException.class,
                        () -> statement.execute("SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='LIFE_STOCK_SHORTAGE'"));
                assertThat(error.getSQLState()).isEqualTo("45000");
                assertThat(error.getMessage()).isEqualTo("LIFE_STOCK_SHORTAGE");
                System.out.printf("TRACE prime-driver ms=%.2f%n", (System.nanoTime() - start) / 1e6);
            }
        }
        if (diagnostics != null && Boolean.getBoolean("life.test.prime-translator")) {
            // 仅预加载翻译器与数据库错误码，隔离真实下单、库存触发器和驱动首次抛错的开销。
            long start = System.nanoTime();
            new org.mybatis.spring.MyBatisExceptionTranslator(db.getDataSource(), false);
            System.out.printf("TRACE prime-translator ms=%.2f%n", (System.nanoTime() - start) / 1e6);
        }
        if (diagnostics != null && Boolean.getBoolean("life.test.prime-shortage")) {
            // 仅修改临时库中的一份演示库存，确认缺货路径已完整回滚再恢复起点。
            var buyer = buyers.getFirst();
            String update = "UPDATE life_stock SET available=? WHERE merchant_id=2 AND kind='dish' AND product_id=3 AND available=?";
            assertThat(db.update(update, 0, 10)).isOne();
            long start = System.nanoTime();
            var failure = buyer.flow.call("POST", "/user/order/submit?shopId=2", buyer.user, buyer.payload, false);
            System.out.printf("TRACE prime-shortage ms=%.2f%n", (System.nanoTime() - start) / 1e6);
            assertThat(failure.asString()).isEqualTo(StockMessageConstant.SHORTAGE);
            assertThat(db.queryForObject("SELECT COUNT(*) FROM life_orders WHERE merchant_id=2", Integer.class)).isZero();
            assertThat(db.queryForObject("SELECT COUNT(*) FROM life_shopping_cart WHERE merchant_id=2", Integer.class))
                    .isEqualTo(CLIENTS * size);
            assertThat(db.update(update, 10, 0)).isOne();
        }
        var winners = limited(buyers, "order", List.of());
        if (diagnostics != null) {
            // 失败购物袋原样保留，只给成交用户重新加购，第二轮仍为 32 人争抢 10 份。
            for (int index : winners.keySet()) {
                var buyer = buyers.get(index);
                fill(buyer.flow, buyer.user, index);
            }
            winners = limited(buyers, "order-warm", List.copyOf(winners.values()));
        }
        duplicate(buyers.get(winners.keySet().iterator().next()), diagnostics == null ? 10 : 20);
    }

    /**
     * 比较首次和再次下单，并核对历史订单没有被覆盖。
     * @param buyers 备好购物袋的顾客
     * @param name 批次名称
     * @param history 上一批已取消的订单
     * @return 成交顾客序号及其订单编号
     * @throws Exception 请求失败
     */
    private java.util.Map<Integer, Long> limited(List<Buyer> buyers, String name, List<Long> history) throws Exception {
        var winners = new ConcurrentHashMap<Integer, Long>();
        int accepted = batch(name, 1, index -> {
            var buyer = buyers.get(index);
            var result = buyer.flow.send("POST", "/user/order/submit?shopId=2", buyer.user,
                    buyer.payload, "authentication");
            if (result.required("code").asInt() == 0) {
                assertThat(result.required("msg").asString()).isEqualTo(StockMessageConstant.SHORTAGE);
                return false;
            }
            assertThat(result.required("code").asInt()).isOne();
            winners.put(index, result.required("data").required("id").asLong());
            return true;
        });
        assertThat(accepted).isEqualTo(10);
        var expected = new ArrayList<>(history);
        expected.addAll(winners.values());
        assertThat(db.queryForList("SELECT id FROM life_orders WHERE merchant_id=2", Long.class))
                .containsExactlyInAnyOrderElementsOf(expected);
        assertThat(db.queryForObject("SELECT COUNT(DISTINCT user_id) FROM life_shopping_cart WHERE merchant_id=2",
                Integer.class)).isEqualTo(CLIENTS - accepted);
        String stock = "SELECT available FROM life_stock WHERE merchant_id=2 AND kind='dish' AND product_id=3";
        String reserved = "SELECT COUNT(*) FROM life_reservation WHERE merchant_id=2";
        assertThat(db.queryForObject(stock, Integer.class)).isZero();
        assertThat(db.queryForObject(reserved, Integer.class)).isEqualTo(10 * size);
        String inventory = "SELECT available FROM life_stock WHERE merchant_id=2 AND kind='dish' AND product_id<>4";
        assertThat(db.queryForList(inventory, Integer.class)).hasSize(size).containsOnly(0);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM life_order_detail WHERE merchant_id=2", Integer.class))
                .isEqualTo(expected.size() * size);
        assertThat(db.queryForList("SELECT COUNT(*) FROM life_shopping_cart WHERE merchant_id=2 GROUP BY user_id", Integer.class))
                .hasSize(CLIENTS - accepted).containsOnly(size);
        menu(buyers.getFirst().flow, 2, true);
        menu(buyers.getFirst().flow, 25, false);
        for (var entry : winners.entrySet()) {
            var buyer = buyers.get(entry.getKey());
            for (int i = 0; i < 2; i++) {
                buyer.flow.call("PUT", "/user/order/cancel/" + entry.getValue() + "?shopId=2", buyer.user, "", true);
            }
        }
        assertThat(db.queryForObject(stock, Integer.class)).isEqualTo(10);
        assertThat(db.queryForObject(reserved, Integer.class)).isZero();
        assertThat(db.queryForList(inventory, Integer.class)).hasSize(size).containsOnly(10);
        menu(buyers.getFirst().flow, 2, false);

        return winners;
    }

    /**
     * 复用已取消订单的空购物袋，重新加购一份后模拟同一用户连续点击提交。
     * @param buyer 成交顾客
     * @param previous 已取消的订单数
     * @throws Exception 请求失败
     */
    private void duplicate(Buyer buyer, int previous) throws Exception {
        String stock = "SELECT available FROM life_stock WHERE merchant_id=2 AND kind='dish' AND product_id=3";
        String reserved = "SELECT COUNT(*) FROM life_reservation WHERE merchant_id=2";
        buyer.flow.call("POST", "/user/shoppingCart/add?shopId=2", buyer.user, "{\"dishId\":3}", true);
        var ids = ConcurrentHashMap.<Long>newKeySet();
        int submitted = batch("same-cart", 1, index -> {
            var result = buyer.flow.send("POST", "/user/order/submit?shopId=2", buyer.user,
                    buyer.payload, "authentication");
            if (result.required("code").asInt() == 0) {
                assertThat(result.required("msg").asString()).isEqualTo(MessageConstant.SHOPPING_CART_IS_NULL);
                return false;
            }
            assertThat(result.required("code").asInt()).isOne();
            ids.add(result.required("data").required("id").asLong());
            return true;
        });
        assertThat(submitted).isOne();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM life_orders WHERE merchant_id=2", Integer.class)).isEqualTo(previous + 1);
        assertThat(db.queryForObject(stock, Integer.class)).isEqualTo(9);
        assertThat(db.queryForObject(reserved, Integer.class)).isOne();
        buyer.flow.call("PUT", "/user/order/cancel/" + ids.iterator().next() + "?shopId=2", buyer.user, "", true);
        assertThat(db.queryForObject(stock, Integer.class)).isEqualTo(10);
        assertThat(db.queryForObject(reserved, Integer.class)).isZero();
    }

    /**
     * 先压测空缓存与预热后的双店菜单，再用独立顾客会话抢券、抢购同一菜品。
     * @throws Exception 请求、准备或校验失败
     */
    @Test
    void load() throws Exception {
        assertThat(diagnostics != null).isEqualTo(Boolean.getBoolean("life.test.diagnose"));
        redis.opsForValue().set("shop:status:2", "1");
        var flows = new ArrayList<FulfilmentFlow>();
        try {
            for (int i = 0; i < CLIENTS; i++) {
                flows.add(new FulfilmentFlow(HttpClient.newBuilder().cookieHandler(new CookieManager()).build(), port, db));
            }
            // 保留首批热读，再测两批以区分启动抖动与稳定期长尾。
            int[] batches = diagnostics == null ? new int[]{1, 5, 50} : new int[]{1, 5, 50, 50, 50};
            for (int repeats : batches) {
                long reads = count("takeout.cache.redis");
                long loads = count("takeout.cache.load");
                double hits = metrics.find("takeout.cache.local.read").tag("result", "hit").counters()
                        .stream().mapToDouble(c -> c.count()).sum();
                int success = batch(repeats == 1 ? "cold" : repeats == 5 ? "warmup" : "hot", repeats, index -> {
                    menu(flows.get(index), index % 2 == 0 ? 2 : 25, false);
                    return true;
                });
                assertThat(success).isEqualTo(CLIENTS * repeats);
                double local = metrics.find("takeout.cache.local.read").tag("result", "hit").counters()
                        .stream().mapToDouble(c -> c.count()).sum() - hits;
                long sources = count("takeout.cache.load") - loads;
                String mode = System.getProperty("life.test.load");
                System.out.printf("P13 menu mode=%s redis=%d loads=%d localHits=%.0f%n",
                        mode, count("takeout.cache.redis") - reads, sources, local);
                if (repeats == 1) assertThat(sources).isPositive();
                if (repeats == 50) {
                    assertThat(sources).isZero();
                    if ("local".equals(mode)) assertThat(local).isPositive();
                    else assertThat(local).isZero();
                }
            }
            var buyers = new ArrayList<Buyer>();
            for (int i = 0; i < CLIENTS; i++) buyers.add(prepare(flows.get(i), i));
            sale(buyers);
            orders(buyers);
        } finally {
            flows.forEach(flow -> flow.http().close());
        }
    }
}
