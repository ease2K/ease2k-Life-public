package com.ease2k.life.server;

import com.ease2k.life.merchant.PlatformShopService;

import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.dto.CategoryPageQueryDTO;
import com.ease2k.life.takeout.messaging.OrderEventConsumers;
import com.ease2k.life.takeout.messaging.OrderMessages;
import com.ease2k.life.takeout.messaging.OutboxService;
import com.ease2k.life.takeout.messaging.RealtimeStatsService;
import com.ease2k.life.marketing.DeliveryCouponService;
import com.ease2k.life.user.utils.EmailHmacUtils;
import com.ease2k.life.review.utils.RedisConstants;
import jakarta.servlet.http.Cookie;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;
import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.mapper.ShopMapper;
import com.ease2k.life.merchant.service.ShopService;
import com.ease2k.life.takeout.service.CategoryService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.ease2k.life.takeout.authorization.MerchantScope;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 仅由隔离测试脚本启用，验证一个容器内的真实双库、缓存、鉴权与分页。
 */
@Tag("life-db")
@EnabledIfSystemProperty(named = "life.test.mysql", matches = "[0-9]+")
@EnabledIfSystemProperty(named = "life.test.redis", matches = "[0-9]+")
@AutoConfigureMockMvc
@org.junit.jupiter.api.TestMethodOrder(org.junit.jupiter.api.MethodOrderer.OrderAnnotation.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        "life.dispatch.initial-delay=600000",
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
        "review.seckill.consumer=false"
})
class LifeIntegrationTest {
    @Autowired com.ease2k.life.server.analytics.PlatformAnalyticsService analyticsService;
    @Autowired EmailHmacUtils emailHmac;
    @Autowired MockMvc mvc;
    @Autowired StringRedisTemplate redis;
    @Autowired ShopMapper shops;
    @Autowired ShopService shopService;
    @Autowired CategoryService categories;
    @Autowired PlatformShopService platformShops;
    @Autowired @Qualifier("scheduledMerchants") java.util.function.Supplier<List<Long>> scheduled;
    @Autowired @Qualifier("orderRecipient") java.util.function.BiPredicate<Long, String> recipient;
    @Autowired com.ease2k.life.takeout.mapper.OrderMapper orderMapper;
    @Autowired com.ease2k.life.takeout.task.OrderTask orderTask;
    @Autowired JdbcTemplate takeout;
    @Autowired @Qualifier("reviewNamedParameterJdbcTemplate") org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate review;
    @Autowired TransactionTemplate reviewTx;
    @Autowired @Qualifier("transactionManager") PlatformTransactionManager takeoutManager;

    /**
     * 空事务和单独的点评事务都不能锁外卖券，只有外卖事务可进入业务校验。
     * @param coupons 当前容器中的营销服务代理
     */
    @Test
    void couponRequiresTakeoutTransaction(@Autowired DeliveryCouponService coupons) {
        var subtotal = java.math.BigDecimal.TEN;
        assertThatThrownBy(() -> coupons.reserve(1L, 2L, -1L, "missing", subtotal))
                .isInstanceOf(IllegalTransactionStateException.class);
        reviewTx.executeWithoutResult(status ->
                assertThatThrownBy(() -> coupons.reserve(1L, 2L, -1L, "missing", subtotal))
                        .isInstanceOf(IllegalTransactionStateException.class));
        new TransactionTemplate(takeoutManager).executeWithoutResult(status ->
                assertThat(coupons.reserve(1L, 2L, -1L, "missing", subtotal))
                        .isEqualTo(DeliveryCouponService.Rejection.UNAVAILABLE));
    }

    /**
     * 真实装配后检查两套 XML 归属、同名用户实体别名和每个订单任务的注册次数。
     * @param review 点评会话工厂
     * @param takeout 外卖会话工厂
     * @param scheduler 当前容器的定时任务注册器
     */
    @Test
    void moduleBindings(@Autowired @Qualifier("reviewSessions") SqlSessionFactory review,
                        @Autowired @Qualifier("takeoutSessions") SqlSessionFactory takeout,
                        @Autowired ScheduledAnnotationBeanPostProcessor scheduler) {
        var content = review.getConfiguration();
        var orders = takeout.getConfiguration();
        String voucher = "com.ease2k.life.marketing.mapper.VoucherMapper.queryVoucherOfShop";
        String lock = "com.ease2k.life.takeout.mapper.OrderMapper.lockMerchant";
        assertThat(content.hasStatement(voucher)).isTrue();
        assertThat(orders.hasStatement(voucher)).isFalse();
        assertThat(orders.hasStatement(lock)).isTrue();
        assertThat(content.hasStatement(lock)).isFalse();
        assertThat(content.getTypeAliasRegistry().<Object>resolveAlias("User").getName())
                .isEqualTo("com.ease2k.life.user.entity.User");
        assertThat(orders.getTypeAliasRegistry().<Object>resolveAlias("User").getName())
                .isEqualTo("com.ease2k.life.takeout.entity.User");
        // Spring 包装了 Runnable，任务描述仍保留原方法的声明类和方法名。
        String prefix = com.ease2k.life.takeout.task.OrderTask.class.getName() + ".";
        var methods = scheduler.getScheduledTasks().stream().map(Object::toString)
                .filter(name -> name.startsWith(prefix)).map(name -> name.substring(prefix.length())).toList();
        assertThat(methods).containsExactlyInAnyOrder("processTimeoutOrder", "processOverdueDeliveryOrders");
    }

    /**
     * 限制临时池只有一条物理连接，验证换店、离开请求后审计变量不会残留。
     */
    @Test
    void reusedMerchantConnection() {
        try (var source = new MerchantDataSource()) {
            source.setJdbcUrl("jdbc:mysql://127.0.0.1:" + System.getProperty("life.test.mysql")
                    + "/p3_test?serverTimezone=UTC");
            source.setUsername("root");
            source.setMaximumPoolSize(1);
            var jdbc = new JdbcTemplate(source);
            String state = "SELECT CONCAT(CONNECTION_ID(),':',@life_shop,':',IFNULL(@life_actor,0),':',@life_stock_edit)";
            Long connection = jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class);
            MerchantScope.within(2, () -> {
                assertThat(jdbc.queryForObject(state, String.class)).isEqualTo(connection + ":2:0:0");
                // 同门店重复借用同一物理连接，直接核对 MySQL 会话的 SET 次数。
                String sets = "SHOW SESSION STATUS LIKE 'Com_set_option'";
                var before = jdbc.queryForMap(sets);
                assertThat(jdbc.queryForObject(state, String.class)).isEqualTo(connection + ":2:0:0");
                assertThat(jdbc.queryForMap(sets)).isEqualTo(before);
                jdbc.execute("SET @life_actor=42, @life_stock_edit=1");
                assertThat(MerchantScope.within(25, () -> jdbc.queryForObject(state, String.class)))
                        .isEqualTo(connection + ":25:0:0");
                return null;
            });
            assertThat(jdbc.queryForObject(state, String.class)).isEqualTo(connection + ":0:0:0");
        }
    }

    /**
     * 两个模块分别回滚一次实际写入，验证 Mapper 和事务没有串库。
     */
    @Test
    void rollbackByModule() {
        String original = shops.selectById(25).getName();
        reviewTx.executeWithoutResult(status -> {
            assertThat(shopService.updateById(new Shop().setId(25L).setName("临时测试店"))).isTrue();
            assertThat(shops.selectById(25).getName()).isEqualTo("临时测试店");
            status.setRollbackOnly();
        });
        assertThat(shops.selectById(25).getName()).isEqualTo(original);
        String query = "SELECT name FROM category WHERE id=1";
        MerchantScope.within(25, () -> {
            String before = takeout.queryForObject(query, String.class);
            new TransactionTemplate(takeoutManager).executeWithoutResult(status -> {
                assertThat(takeout.update("UPDATE category SET name='临时分类' WHERE id=1")).isOne();
                assertThat(takeout.queryForObject(query, String.class)).isEqualTo("临时分类");
                status.setRollbackOnly();
            });
            assertThat(takeout.queryForObject(query, String.class)).isEqualTo(before);
            return null;
        });
    }

    /**
     * 同线程交替执行 PageHelper 与点评查询，检查计数、页长和序列化格式。
     * @throws Exception 模拟接口调用失败
     */
    @Test
    void pagination() throws Exception {
        var query = new CategoryPageQueryDTO();
        query.setPage(1);
        query.setPageSize(1);
        var page = MerchantScope.within(25, () -> categories.pageQuery(query));
        assertThat(page.getTotal()).isEqualTo(2);
        assertThat((List<?>) page.getRecords()).hasSize(1);
        mvc.perform(get("/shop/of/name?current=2")).andExpect(jsonPath("$.data.length()").value(10))
                .andExpect(jsonPath("$.data[0].id").value(10));
        mvc.perform(get("/shop/25")).andExpect(jsonPath("$.data.createTime").value(
                org.hamcrest.Matchers.containsString("T"))).andExpect(jsonPath("$.data.distance").doesNotHaveJsonPath());
        mvc.perform(get("/user/menu")).andExpect(jsonPath("$.code").value(1));
    }

    /**
     * 仅修改临时 Redis，验证状态变化、故障降级、异常响应与三个身份入口。
     * @throws Exception 模拟接口调用失败
     */
    @Test
    void apiBoundaries() throws Exception {
        for (String value : new String[]{"1", "0", "invalid"}) {
            redis.opsForValue().set("shop:status", value);
            String expected = switch (value) {
                case "1" -> "OPEN";
                case "0" -> "CLOSED";
                default -> "UNKNOWN";
            };
            mvc.perform(get("/shop/25/takeout/status")).andExpect(jsonPath("$.data").value(expected));
        }
        mvc.perform(get("/user/shop/status")).andExpect(jsonPath("$.code").value(0));
        redis.delete("shop:status");
        mvc.perform(get("/shop/1/takeout/status")).andExpect(jsonPath("$.data").value("DISABLED"));
        mvc.perform(get("/shop/999999")).andExpect(jsonPath("$.success").value(false));
        mvc.perform(post("/user/login").contentType("application/json").content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));
        mvc.perform(get("/user/me")).andExpect(status().isUnauthorized());
        mvc.perform(post("/shop/25/takeout")).andExpect(status().isUnauthorized());
        mvc.perform(get("/user/shoppingCart/list")).andExpect(status().isUnauthorized());
        mvc.perform(get("/admin/category/page")).andExpect(status().isUnauthorized());
    }
    /**
     * 仅在隔离 Redis 模拟邮件已送达，走真实注册、登录和会话写入。
     * @param email 测试账号
     * @return 本次登录的点评令牌
     * @throws Exception 模拟登录失败
     */
    private String login(String email) throws Exception {
        redis.opsForValue().set(RedisConstants.EMAIL_CODE_KEY + emailHmac.digest(email), "123456",
                RedisConstants.EMAIL_CODE_TTL);
        var result = mvc.perform(post("/user/login").contentType("application/json")
                .content("{\"email\":\"" + email + "\",\"code\":\"123456\"}"))
                .andExpect(jsonPath("$.success").value(true)).andReturn();
        return new JsonMapper().readTree(result.getResponse().getContentAsByteArray()).get("data").asString();
    }

    /**
     * 还原顾客端收到的非秘密标识与仅浏览器可携带的 Cookie。
     * @param header 顾客请求头
     * @param cookie 浏览器凭据
     */
    private record Entry(String header, Cookie cookie) {}

    /**
     * 验证入口只返回固定页面，原会话令牌与 Cookie 均不出现在地址中。
     * @param token 点评登录令牌
     * @param orders 是否从个人中心进入
     * @return 顾客会话
     * @throws Exception 模拟跳转失败
     */
    private Entry enter(String token, boolean orders) throws Exception {
        var response = mvc.perform(post(orders ? "/user/takeout/orders" : "/shop/25/takeout")
                        .header("authorization", token))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.success").value(true)).andReturn().getResponse();
        var cookie = response.getCookie("life_customer");
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getPath()).isEqualTo("/user");
        String url = new JsonMapper().readTree(response.getContentAsByteArray()).get("data").asString();
        String start = "http://127.0.0.1:5174/#/pages/" + (orders ? "orders" : "index") + "/index?life=";
        assertThat(url).startsWith(start).doesNotContain(token, cookie.getValue());
        return new Entry("life:" + url.substring(start.length()), cookie);
    }

    /**
     * 验证首次点餐、重复登录、不同用户购物袋隔离、打烊查单及两种退出。
     * @throws Exception 模拟接口调用失败
     */
    @Test
    void lifeSignIn() throws Exception {
        String cart = "/user/shoppingCart/list";
        String first = login("alice@example.com");
        mvc.perform(get("/user/me").header("authorization", first))
                .andExpect(jsonPath("$.data.takeoutOrders").value(true));
        mvc.perform(post("/user/takeout/orders")).andExpect(status().isUnauthorized());
        redis.opsForValue().set("shop:status", "1");
        // 同一账号同时进入两个页面，顾客主键唯一，浏览器凭据各自独立。
        Entry alice;
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start = new java.util.concurrent.CyclicBarrier(2);
            java.util.concurrent.Callable<Entry> open = () -> {
                start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return enter(first, false);
            };
            var one = pool.submit(open);
            var two = pool.submit(open);
            alice = one.get(15, java.util.concurrent.TimeUnit.SECONDS);
            Entry other = two.get(15, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(other.header.substring(0, other.header.indexOf('.')))
                    .isEqualTo(alice.header.substring(0, alice.header.indexOf('.')));
            assertThat(other.header).isNotEqualTo(alice.header);
            mvc.perform(get(cart).header("authentication", alice.header).cookie(other.cookie))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/user/shoppingCart/add").header("authentication", alice.header).cookie(alice.cookie)
                .contentType("application/json").content("{\"dishId\":2}"))
                .andExpect(jsonPath("$.code").value(1)).andExpect(jsonPath("$.data[0].dishId").value(2));
        mvc.perform(get(cart).header("authentication", alice.header)).andExpect(status().isUnauthorized());
        // 仅携带 Life 身份时，查询访客会话不能为该账号签发独立令牌。
        mvc.perform(post("/user/user/h5/guest").header("authentication", alice.header).cookie(alice.cookie)
                .contentType("application/json").content("{\"create\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data").doesNotExist());
        mvc.perform(get("/admin/category/page").header("authentication", alice.header).cookie(alice.cookie))
                .andExpect(status().isUnauthorized());
        Entry bob = enter(login("bob@example.com"), false);
        mvc.perform(get(cart).header("authentication", alice.header).cookie(bob.cookie))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(cart).header("authentication", bob.header).cookie(bob.cookie))
                .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(post("/user/user/logout").header("authentication", bob.header).cookie(bob.cookie))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(cart).header("authentication", bob.header).cookie(bob.cookie))
                .andExpect(status().isUnauthorized());

        redis.opsForValue().set("shop:status", "0");
        mvc.perform(post("/shop/25/takeout").header("authorization", first))
                .andExpect(jsonPath("$.success").value(false)).andExpect(cookie().doesNotExist("life_customer"));
        String next = login("alice@example.com");
        Entry again = enter(next, true);
        mvc.perform(get("/user/order/historyOrders?page=1&pageSize=10").header("authentication", again.header)
                .cookie(again.cookie)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(cart).header("authentication", again.header).cookie(again.cookie))
                .andExpect(jsonPath("$.data[0].dishId").value(2));
        mvc.perform(post("/user/logout").header("authorization", next)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(cart).header("authentication", again.header).cookie(again.cookie))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(cart).header("authentication", alice.header).cookie(alice.cookie))
                .andExpect(jsonPath("$.code").value(1));
        assertThat(takeout.queryForObject("SELECT COUNT(*) FROM user WHERE openid LIKE 'life:%'", Long.class))
                .isEqualTo(2L);
    }

    /**
     * 为隔离库中的员工生成仅供本次登录的密码。
     * @param username 测试账号
     * @return 员工令牌
     * @throws Exception 登录失败
     */
    private String employee(String username) throws Exception {
        String password = "Test!" + java.util.UUID.randomUUID();
        String hash = at.favre.lib.crypto.bcrypt.BCrypt.withDefaults().hashToString(10, password.toCharArray());
        takeout.update("UPDATE life_employee SET password=?,status=1 WHERE username=?", hash, username);
        return signInEmployee(username, password);
    }

    /**
     * 验证真实的店长初始密码登录。
     * @param username 员工名
     * @param password 测试密码
     * @return 员工令牌
     * @throws Exception 模拟请求失败
     */
    private String signInEmployee(String username, String password) throws Exception {
        var response = mvc.perform(post("/admin/employee/login").contentType("application/json")
                .content(new JsonMapper().writeValueAsString(java.util.Map.of("username", username, "password", password))))
                .andExpect(jsonPath("$.code").value(1)).andReturn().getResponse();
        var json = new JsonMapper();
        var login = json.readTree(response.getContentAsByteArray()).get("data");
        String token = login.get("token").asString();
        // 所有新建、重置及直接更新密码的测试账号都必须先走完真实改密流程。
        mvc.perform(get("/admin/employee/me").header("token", token)).andExpect(jsonPath("$.data.mustChange").value(true));
        mvc.perform(get("/admin/merchant/current").header("token", token)).andExpect(status().isForbidden());
        String next = "Updated!" + java.util.UUID.randomUUID();
        mvc.perform(put("/admin/employee/editPassword").header("token", token).contentType("application/json")
                .content(json.writeValueAsString(java.util.Map.of("empId", login.get("id").asLong(),
                        "oldPassword", password, "newPassword", next)))).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/admin/employee/me").header("token", token)).andExpect(status().isUnauthorized());
        var fresh = mvc.perform(post("/admin/employee/login").contentType("application/json")
                .content(json.writeValueAsString(java.util.Map.of("username", username, "password", next))))
                .andExpect(jsonPath("$.code").value(1)).andReturn().getResponse();
        String active = json.readTree(fresh.getContentAsByteArray()).get("data").get("token").asString();
        mvc.perform(get("/admin/employee/me").header("token", active)).andExpect(jsonPath("$.data.mustChange").value(false));
        return active;
    }

    /**
     * 模拟重复领取、他人持券和未达门槛，确认均不能错误抵扣。
     * @param user 点餐用户
     * @param token 对应点评令牌
     * @return 本店活动编号
     * @throws Exception 请求执行失败
     */
    private long checkCoupons(Entry user, String token) throws Exception {
        // 游客只能浏览，重复领取及跨店查询不应多发券。
        long coupon = takeout.queryForObject("SELECT id FROM life_coupon WHERE merchant_id=2", Long.class);
        String claim = "/voucher/delivery/claim/" + coupon;
        mvc.perform(get("/voucher/delivery/shop/2")).andExpect(jsonPath("$.data[0].state").value("NEW"));
        mvc.perform(post(claim)).andExpect(status().isUnauthorized());
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(claim).header("authorization", token)).andExpect(jsonPath("$.success").value(true));
        }
        String wallet = "/user/order/coupons?shopId=";
        mvc.perform(get(wallet + 25).cookie(user.cookie).header("authentication", user.header))
                .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get(wallet + 2).cookie(user.cookie).header("authentication", user.header))
                .andExpect(jsonPath("$.data.length()").value(1));
        // 另一个人领取的券不能由当前顾客提交。本人领取后仍不能用配送费凑满 7 元。
        takeout.update("""
                INSERT INTO life_coupon(merchant_id,minimum,discount,starts,expires)
                SELECT merchant_id,700,100,starts,expires FROM life_coupon WHERE id=?
                """, coupon);
        Long other = takeout.queryForObject("SELECT id FROM life_coupon WHERE minimum=700", Long.class);
        String path = "/voucher/delivery/claim/" + other;
        mvc.perform(post(path).header("authorization", login("alice@example.com")))
                .andExpect(jsonPath("$.success").value(true));
        rejectCoupon(user, other, com.ease2k.life.takeout.constant.CouponMessageConstant.UNAVAILABLE);
        mvc.perform(post(path).header("authorization", token)).andExpect(jsonPath("$.success").value(true));
        rejectCoupon(user, other, com.ease2k.life.takeout.constant.CouponMessageConstant.MINIMUM);
        takeout.update("UPDATE life_coupon SET starts='2020-01-01',expires='2020-02-01' WHERE id=?", other);
        rejectCoupon(user, other, com.ease2k.life.takeout.constant.CouponMessageConstant.UNAVAILABLE);
        mvc.perform(post(path).header("authorization", token)).andExpect(jsonPath("$.success").value(false));
        return coupon;
    }

    /**
     * 提交含伪造总额的完整订单，验证服务端拒绝不可用的券。
     * @param user 当前顾客会话
     * @param id 券活动编号
     * @param expected 预期拒绝原因
     * @throws Exception 请求执行失败
     */
    private void rejectCoupon(Entry user, long id, String expected) throws Exception {
        String body = """
                {"addressBookId":100,"couponId":%d,"amount":0,"tablewareNumber":0,"tablewareStatus":0,"deliveryStatus":1}
                """.formatted(id);
        mvc.perform(post("/user/order/submit?shopId=2").cookie(user.cookie).header("authentication", user.header)
                .contentType("application/json").content(body)).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value(expected));
    }

    /**
     * 两个员工交替访问，校验门店归属、冷热菜单、开关、库存和顾客订单隔离。
     * @throws Exception 模拟请求失败
     */
    @Test
    void merchants() throws Exception {
        String owner = employee("shop2");
        String admin = employee("admin");
        mvc.perform(get("/admin/merchant/current?shopId=25").header("token", owner))
                .andExpect(jsonPath("$.data.id").value(2));
        mvc.perform(get("/admin/merchant/current?shopId=2").header("token", admin))
                .andExpect(jsonPath("$.data.id").value(25));
        mvc.perform(get("/user/menu?shopId=1")).andExpect(status().isForbidden());
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/user/menu?shopId=2")).andExpect(jsonPath("$.data.dishes.length()").value(2))
                    .andExpect(jsonPath("$.data.dishes[*].name").value(org.hamcrest.Matchers.hasItem("招牌热干面")));
            mvc.perform(get("/user/menu?shopId=25")).andExpect(jsonPath("$.data.dishes.length()").value(2))
                    .andExpect(jsonPath("$.data.dishes[*].name").value(org.hamcrest.Matchers.hasItem("柠檬茶")));
        }
        mvc.perform(get("/user/shop/delivery?shopId=2")).andExpect(jsonPath("$.data.name").value("早安三镇·热干面"));
        redis.opsForValue().set("shop:status", "1");
        mvc.perform(put("/admin/shop/0?shopId=25").header("token", owner)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/shop/2/takeout/status")).andExpect(jsonPath("$.data").value("CLOSED"));
        mvc.perform(get("/shop/25/takeout/status")).andExpect(jsonPath("$.data").value("OPEN"));
        mvc.perform(put("/admin/shop/1").header("token", owner)).andExpect(jsonPath("$.code").value(1));
        String token = login("bob@example.com");
        mvc.perform(post("/shop/2/takeout").header("authorization", token))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.endsWith("&shopId=2")));
        Entry user = enter(token, true);
        long uid = Long.parseLong(user.header.substring(5, user.header.indexOf('.')));
        takeout.update("INSERT INTO address_book(id,user_id,consignee,phone,detail) VALUES(100,?,'测试','123','测试地址')", uid);
        String add = "/user/shoppingCart/add?shopId=2";
        mvc.perform(post(add).cookie(user.cookie).header("authentication", user.header)
                .contentType("application/json").content("{\"dishId\":2}")).andExpect(jsonPath("$.code").value(0));
        mvc.perform(post(add).cookie(user.cookie).header("authentication", user.header)
                .contentType("application/json").content("{\"dishId\":3}")).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/user/shoppingCart/list?shopId=25").cookie(user.cookie).header("authentication", user.header))
                .andExpect(jsonPath("$.data.length()").value(0));
        String stock = "/admin/merchant/stock";
        // 预警跨页读取本店在售商品，不得拼入其他门店的名称或状态。
        mvc.perform(get(stock).header("token", owner)).andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].productId").exists())
                .andExpect(jsonPath("$.data[*].name").value(org.hamcrest.Matchers.hasItem("招牌热干面")))
                .andExpect(jsonPath("$.data[*].name").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("柠檬茶"))))
                .andExpect(jsonPath("$.data[0].status").value(1));
        String sold = "{\"kind\":\"dish\",\"productId\":3,\"expected\":10,\"available\":0}";
        mvc.perform(put(stock).header("token", admin).contentType("application/json").content(sold))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(put(stock).header("token", owner).contentType("application/json").content(sold))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/user/menu?shopId=2")).andExpect(jsonPath("$.data.dishes.length()").value(1));
        String submit = "/user/order/submit?shopId=2";
        long coupon = checkCoupons(user, token);
        String state = "SELECT state FROM life_coupon_claim WHERE coupon_id=" + coupon;
        String payload = """
                {"addressBookId":100,"couponId":%d,"tablewareNumber":0,"tablewareStatus":0,"deliveryStatus":1}
                """.formatted(coupon);
        mvc.perform(post(submit).cookie(user.cookie).header("authentication", user.header)
                .contentType("application/json").content(payload))
                .andExpect(jsonPath("$.msg").value(StockMessageConstant.SHORTAGE));
        assertThat(takeout.queryForObject(state, String.class)).isEqualTo("AVAILABLE");
        assertThat(takeout.queryForObject("SELECT COUNT(*) FROM life_orders WHERE merchant_id=2", Long.class)).isZero();
        mvc.perform(put(stock).header("token", owner).contentType("application/json")
                .content("{\"kind\":\"dish\",\"productId\":3,\"expected\":0,\"available\":1}"))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(post(submit).cookie(user.cookie).header("authentication", user.header)
                .contentType("application/json").content(payload)).andExpect(jsonPath("$.code").value(1));
        // 两次人工调整应有且仅有两条记录，跨店失败和自动扣减都不能记为员工调整。
        mvc.perform(get("/admin/audit?action=STOCK&actor=shop2").header("token", owner))
                .andExpect(jsonPath("$.data.total").value(2));
        String quantity = "SELECT available FROM life_stock WHERE merchant_id=2 AND product_id=3 AND kind='dish'";
        assertThat(takeout.queryForObject(quantity, Long.class)).isZero();
        Long order = takeout.queryForObject("SELECT id FROM life_orders WHERE merchant_id=2", Long.class);
        // 换一次平台登录仍能按原顾客主键查到刚才的订单。
        Entry returning = enter(login("bob@example.com"), true);
        mvc.perform(get("/user/order/historyOrders?shopId=2&page=1&pageSize=10")
                        .header("authentication", returning.header).cookie(returning.cookie))
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(order));
        // 同一订单、同一统计区间切换员工，缓存命中也必须执行本店隔离。
        mvc.perform(get("/admin/order/details/" + order).header("token", admin)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get("/admin/order/details/" + order).header("token", owner)).andExpect(jsonPath("$.code").value(1));
        var day = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));
        String report = "/admin/report/userStatistics?begin=" + day.minusDays(1) + "&end=" + day.plusDays(1);
        mvc.perform(get(report).header("token", owner)).andExpect(jsonPath("$.data.totalUserList").value("0,1,1"));
        mvc.perform(get(report).header("token", admin)).andExpect(jsonPath("$.data.totalUserList").value("0,0,0"));
        mvc.perform(get("/user/takeout/shops").header("authorization", token)).andExpect(jsonPath("$.data.length()").value(2));
        mvc.perform(post("/user/takeout/orders?shopId=2").header("authorization", token))
                .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.endsWith("&shopId=2")));
        // 6 元商品减 1 元，配送 6 元与打包 1 元原价收取，支付后核销。
        assertThat(takeout.queryForObject(state, String.class)).isEqualTo("LOCKED");
        assertThat(takeout.queryForObject("SELECT amount FROM life_orders WHERE id=?", java.math.BigDecimal.class, order))
                .isEqualByComparingTo("12.00");
        String number = takeout.queryForObject("SELECT number FROM life_orders WHERE id=?", String.class, order);
        mvc.perform(put("/user/order/payment?shopId=2").cookie(user.cookie).header("authentication", user.header)
                .contentType("application/json").content("{\"orderNumber\":\"" + number + "\"}"))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/voucher/delivery/mine").header("authorization", token))
                .andExpect(jsonPath("$.data[*].state").value(org.hamcrest.Matchers.hasItems("USED", "EXPIRED")));
        String cancel = "/user/order/cancel/" + order;
        mvc.perform(put(cancel + "?shopId=25").cookie(user.cookie).header("authentication", user.header))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(put(cancel + "?shopId=2").cookie(user.cookie).header("authentication", user.header))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(put(cancel + "?shopId=2").cookie(user.cookie).header("authentication", user.header));
        assertThat(takeout.queryForObject(quantity, Long.class)).isOne();
        assertThat(takeout.queryForObject(state, String.class)).isEqualTo("RETURNED");

        assertThat(takeout.queryForObject("SELECT COUNT(*) FROM life_audit WHERE action='ORDER_CANCEL' "
                + "AND actor_id IS NULL AND target_id=?", Long.class, order)).isOne();

        // 超时任务没有 HTTP 上下文，须按门店重新绑定并执行回补。
        mvc.perform(post(add).cookie(user.cookie).header("authentication", user.header)
                .contentType("application/json").content("{\"dishId\":3}")).andExpect(jsonPath("$.code").value(1));
        mvc.perform(post(submit).cookie(user.cookie).header("authentication", user.header)
                .contentType("application/json").content(payload))
                .andExpect(jsonPath("$.code").value(1));
        assertThat(takeout.queryForObject(quantity, Long.class)).isZero();
        takeout.update("UPDATE life_orders SET order_time=NOW()-INTERVAL 2 DAY WHERE merchant_id=2 AND status=1");
        orderTask.processTimeoutOrder();
        // 重跑同一轮超时扫描，已取消的订单不得再次回补库存或返券。
        orderTask.processTimeoutOrder();
        assertThat(takeout.queryForObject(quantity, Long.class)).isOne();
        assertThat(takeout.queryForObject(state, String.class)).isEqualTo("RETURNED");
        assertThat(takeout.queryForObject("SELECT COUNT(*) FROM life_orders WHERE merchant_id=2 AND status=6",
                Long.class)).isEqualTo(2L);
    }

    /**
     * 两个并发事务抢最后一份套餐，只有一个提交成功。
     * @throws Exception 并发执行失败
     */
    @Test
    void lastServing() throws Exception {
        takeout.update("UPDATE life_stock SET available=1 WHERE merchant_id=25 AND kind='setmeal' AND product_id=1");
        var start = new java.util.concurrent.CyclicBarrier(2);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> reserve = () -> {
                start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                try {
                    return MerchantScope.within(25, () -> new TransactionTemplate(takeoutManager).execute(tx ->
                            takeout.update("INSERT INTO order_detail(order_id,setmeal_id,name,number,amount) "
                                    + "VALUES(999,1,'最后一份',1,15)") == 1));
                } catch (org.springframework.dao.DataAccessException failure) {
                    assertThat(failure.getMostSpecificCause().getMessage()).contains("LIFE_STOCK_SHORTAGE");
                    return false;
                }
            };
            var first = pool.submit(reserve);
            var second = pool.submit(reserve);
            assertThat(first.get()).isNotEqualTo(second.get());
        }
        assertThat(takeout.queryForObject("SELECT available FROM life_stock WHERE merchant_id=25 AND kind='setmeal' AND product_id=1", Long.class)).isZero();
    }

    /**
     * 从三店汇总中按编号核对新店，排序随业绩变化。
     * @param platform 平台凭据
     * @param days 查询周期
     * @param enabled 是否开通
     * @param orders 下单量
     * @param completed 已完成量
     * @param turnover 已完成金额
     * @throws Exception 模拟平台请求失败
     */
    private void checkPerformance(String platform, int days, boolean enabled, int orders, int completed,
                                  String turnover) throws Exception {
        var response = mvc.perform(get("/admin/platform/shops/performance?days=" + days).header("token", platform))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.length()").value(3)).andReturn().getResponse();
        var mapper = new JsonMapper();
        var rows = mapper.treeToValue(mapper.readTree(response.getContentAsByteArray()).get("data"),
                PlatformShopService.Performance[].class);
        assertThat(rows).filteredOn(row -> row.id() == 3).singleElement().satisfies(row -> {
            assertThat(row.enabled()).isEqualTo(enabled);
            assertThat(row.orders()).isEqualTo(orders);
            assertThat(row.completed()).isEqualTo(completed);
            assertThat(row.turnover()).isEqualByComparingTo(turnover);
        });
    }

    /**
     * 走同一个登录入口，验证平台与门店双向隔离、开通回滚、停用和恢复。
     * @throws Exception 模拟管理请求失败
     */
    @Test
    void platformAdministration() throws Exception {
        MerchantScope.within(25, () -> takeout.update("INSERT INTO employee(username,name,password,permission_mask) "
                + "VALUES('test_staff','普通员工','',31)"));
        String platform = employee("life_platform");
        String staff = employee("test_staff");
        String legacy = employee("admin");
        String path = "/admin/platform/shops";
        String service = path + "/3/takeout";
        String performance = path + "/performance";
        mvc.perform(get(performance)).andExpect(status().isUnauthorized());
        mvc.perform(get(performance + "?days=31").header("token", platform))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value(com.ease2k.life.merchant.constant.PlatformShopMessageConstant.INVALID));
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        for (String account : List.of(legacy, staff)) {
            mvc.perform(get(performance).header("token", account)).andExpect(status().isForbidden());
            mvc.perform(get(path).header("token", account)).andExpect(status().isForbidden());
            mvc.perform(post(service).header("token", account).contentType("application/json")
                    .content("{\"username\":\"shop3\"}")).andExpect(status().isForbidden());
        }
        mvc.perform(get("/admin/employee/me").header("token", staff)).andExpect(jsonPath("$.data.role").value("STAFF"));
        mvc.perform(get("/admin/employee/me").header("token", platform))
                .andExpect(jsonPath("$.data.role").value("PLATFORM")).andExpect(jsonPath("$.data.admin").value(false))
                .andExpect(jsonPath("$.data.permissions.length()").value(0));
        for (String target : List.of("/admin/merchant/current", "/admin/dish/page", "/admin/employee/page",
                "/admin/order/statistics", "/admin/shop/status")) {
            mvc.perform(get(target).header("token", platform)).andExpect(status().isForbidden());
        }
        Long platformId = takeout.queryForObject("SELECT id FROM life_employee WHERE username='life_platform'", Long.class);
        mvc.perform(get("/admin/employee/" + platformId).header("token", legacy)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(put("/admin/employee/" + platformId + "/permissions").header("token", legacy)
                .contentType("application/json").content("{\"permissions\":[]}")).andExpect(jsonPath("$.code").value(0));
        Long staffId = takeout.queryForObject("SELECT id FROM life_employee WHERE username='test_staff'", Long.class);
        mvc.perform(put("/admin/employee/" + staffId + "/permissions").header("token", legacy)
                .contentType("application/json").content("{\"permissions\":[\"PLATFORM_SHOPS\"]}"))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(get(path + "?service=ENABLED&pageSize=1").header("token", platform))
                .andExpect(jsonPath("$.data.total").value(2)).andExpect(jsonPath("$.data.records.length()").value(1));
        mvc.perform(get(path + "?city=武汉&keyword=早安").header("token", platform))
                .andExpect(jsonPath("$.data.records[0].id").value(2));
        // 批量开关及最新营业时段应与单店查询一致，首店和普通店键必须独立。
        String switchKey = "shop:status:2";
        String previous = redis.opsForValue().get(switchKey);
        try {
            redis.opsForValue().set(switchKey, "1");
            takeout.update("INSERT INTO life_audit(merchant_id,action,target_id,detail) "
                    + "VALUES(2,'STORE_RULES_V1',-1,'0|600|1|00:00|00:01|'),"
                    + "(2,'STORE_RULES_V1',-1,'0|600|1|00:00|00:00|')");
            mvc.perform(get(path + "?city=武汉&keyword=早安").header("token", platform))
                    .andExpect(jsonPath("$.data.records[0].business").value("OPEN"));
        } finally {
            takeout.update("DELETE FROM life_audit WHERE merchant_id=2 AND action='STORE_RULES_V1' AND target_id=-1");
            if (previous == null) redis.delete(switchKey);
            else redis.opsForValue().set(switchKey, previous);
        }
        // 重名发生在新增门店之后，确认外卖事务不会留下半开通的商铺。
        mvc.perform(post(service).header("token", platform).contentType("application/json")
                .content("{\"username\":\"shop2\"}")).andExpect(jsonPath("$.code").value(0));
        assertThat(takeout.queryForObject("SELECT COUNT(*) FROM life_merchant WHERE shop_id=3", Long.class)).isZero();
        assertThat(takeout.queryForObject("SELECT COUNT(*) FROM life_audit WHERE merchant_id=3 AND actor_id IS NOT NULL "
                + "AND action='SHOP_OPEN'", Long.class)).isZero();
        var response = mvc.perform(post(service).header("token", platform).contentType("application/json")
                .content("{\"username\":\"shop3\"}")).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value(1)).andReturn().getResponse();
        String initial = new JsonMapper().readTree(response.getContentAsByteArray()).get("data").get("initialPassword").asString();
        String owner = signInEmployee("shop3", initial);
        mvc.perform(get("/admin/employee/me").header("token", owner)).andExpect(jsonPath("$.data.role").value("OWNER"));
        mvc.perform(get("/admin/merchant/current").header("token", owner)).andExpect(jsonPath("$.data.id").value(3));
        mvc.perform(get("/shop/3/takeout/status")).andExpect(jsonPath("$.data").value("CLOSED"));
        mvc.perform(post(service).header("token", platform).contentType("application/json")
                .content("{\"username\":\"shop3b\"}")).andExpect(jsonPath("$.code").value(0));
        mvc.perform(put(service).header("token", owner).contentType("application/json")
                .content("{\"enabled\":false}")).andExpect(status().isForbidden());
        String disable = "{\"enabled\":false}";
        // 新门店无单也须展示，店长不能查看跨店业绩。
        mvc.perform(get(performance).header("token", owner)).andExpect(status().isForbidden());
        checkPerformance(platform, 7, true, 0, 0, "0");
        concurrentDisable();
        // 待接单只计订单量，完成后即使停用也保留营业额。
        checkPerformance(platform, 1, true, 1, 0, "0");
        // 直接验证任务和消息使用的实际 Bean，门店状态变化后不能沿用旧的接收范围。
        Long ownerId = takeout.queryForObject("SELECT id FROM life_employee WHERE username='shop3'", Long.class);
        String orderId = takeout.queryForObject("SELECT id FROM life_orders WHERE merchant_id=3", String.class);
        assertThat(recipient.test(ownerId, orderId)).isTrue();
        assertThat(recipient.test(staffId, orderId)).isFalse();
        mvc.perform(put(service).header("token", platform).contentType("application/json").content(disable))
                .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.msg").value(
                        com.ease2k.life.merchant.constant.PlatformShopMessageConstant.ACTIVE_ORDER));
        takeout.update("UPDATE life_orders SET status=5 WHERE merchant_id=3");
        mvc.perform(put(service).header("token", platform).contentType("application/json").content(disable))
                .andExpect(jsonPath("$.code").value(1));
        checkPerformance(platform, 30, false, 1, 1, "8");
        assertThat(scheduled.get()).contains(2L, 3L, 25L);
        assertThat(recipient.test(ownerId, orderId)).isFalse();
        mvc.perform(get("/user/menu?shopId=3")).andExpect(status().isForbidden());
        mvc.perform(get("/admin/merchant/current").header("token", owner)).andExpect(status().isForbidden());
        mvc.perform(get("/shop/3/takeout/status")).andExpect(jsonPath("$.data").value("DISABLED"));
        mvc.perform(get(path + "?service=DISABLED").header("token", platform)).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(put(service).header("token", platform).contentType("application/json")
                .content("{\"enabled\":true}")).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/admin/merchant/current").header("token", owner)).andExpect(jsonPath("$.data.id").value(3));
        assertThat(takeout.queryForObject("SELECT COUNT(*) FROM life_orders WHERE merchant_id=3", Long.class)).isOne();
        assertThat(recipient.test(ownerId, orderId)).isTrue();
        // 结束后留在停用状态，不影响其他测试的可用门店列表。
        mvc.perform(put(service).header("token", platform).contentType("application/json").content(disable))
                .andExpect(jsonPath("$.code").value(1));
    }

    /**
     * 下单事务已持有共享锁时并发停用，停用必须等提交后看见新订单并拒绝。
     * @throws Exception 线程同步或并发查询失败
     */
    private void concurrentDisable() throws Exception {
        var locked = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var order = pool.submit(() -> MerchantScope.within(3, () ->
                    new TransactionTemplate(takeoutManager).execute(tx -> {
                        assertThat(orderMapper.lockMerchant(3)).isTrue();
                        locked.countDown();
                        try {
                            assertThat(release.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new AssertionError(interrupted);
                        }
                        // 已支付的待接单按看板的上海时间写入，避免 UTC 测试库将订单计入前一天。
                        return takeout.update("INSERT INTO orders(number,status,user_id,address_book_id,order_time,amount,pay_status)"
                                + " VALUES('platform-order',2,1,1,?,8,1)",
                                java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai")));
                    })));
            assertThat(locked.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var disable = pool.submit(() -> platformShops.change(3, false));
            try {
                org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                        disable.get(200, java.util.concurrent.TimeUnit.MILLISECONDS))
                        .isInstanceOf(java.util.concurrent.TimeoutException.class);
            } finally {
                release.countDown();
            }
            assertThat(order.get()).isOne();
            org.assertj.core.api.Assertions.assertThatThrownBy(disable::get)
                    .hasCauseInstanceOf(com.ease2k.life.merchant.exception.PlatformShopException.class)
                    .hasRootCauseMessage(com.ease2k.life.merchant.constant.PlatformShopMessageConstant.ACTIVE_ORDER);
        }
    }

    /**
     * 同一令牌实时增减权限，跨店和保留账号均不能通过重置入口被接管。
     * @throws Exception 模拟管理请求失败
     */
    @Test
    void merchantAccounts() throws Exception {
        String platform = employee("life_platform");
        String owner = employee("shop2");
        String other = employee("admin");
        String owners = "/admin/platform/shops/2/owners";
        var directory = mvc.perform(get(owners).header("token", platform))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].username").value("shop2"))
                .andExpect(jsonPath("$.data[0].password").doesNotExist()).andReturn().getResponse();
        long ownerId = new JsonMapper().readTree(directory.getContentAsByteArray()).get("data").get(0).get("id").asLong();
        String target = owners + "/" + ownerId;
        mvc.perform(get(owners).header("token", owner)).andExpect(status().isForbidden());
        mvc.perform(put(target + "/status").header("token", platform).contentType("application/json")
                .content("{\"enabled\":false}")).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/admin/employee/me").header("token", owner)).andExpect(status().isUnauthorized());
        mvc.perform(put(target + "/status").header("token", platform).contentType("application/json")
                .content("{\"enabled\":true}")).andExpect(jsonPath("$.code").value(1));
        // 恢复账号不能恢复禁用前的会话。
        mvc.perform(get("/admin/employee/me").header("token", owner)).andExpect(status().isUnauthorized());
        mvc.perform(post("/admin/platform/shops/25/owners/" + ownerId + "/reset-password").header("token", platform))
                .andExpect(jsonPath("$.code").value(0));
        owner = resetAndLogin(target + "/reset-password", platform, owner, "shop2");

        // 直接提交角色和门店字段也只能创建本店零权限员工。
        var created = mvc.perform(post("/admin/employee?shopId=25").header("token", owner)
                .contentType("application/json").content("""
                {"username":"sales63","name":"测试员工","phone":"13800000000","sex":"0",
                 "idNumber":"000000000000000000","permissionMask":95,"role":"OWNER"}
                """)).andExpect(jsonPath("$.code").value(1)).andReturn().getResponse();
        String initial = new JsonMapper().readTree(created.getContentAsByteArray()).get("data").get("initialPassword").asString();
        String staff = signInEmployee("sales63", initial);
        String page = "/admin/employee/page?page=1&pageSize=10&name=sales63";
        var result = mvc.perform(get(page).header("token", owner)).andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].role").value("STAFF"))
                .andExpect(jsonPath("$.data.records[0].permissions.length()").value(0)).andReturn().getResponse();
        long id = new JsonMapper().readTree(result.getContentAsByteArray()).get("data").get("records").get(0).get("id").asLong();
        String permissions = "/admin/employee/" + id + "/permissions";
        String reset = "/admin/merchant/staff/" + id + "/reset-password";
        mvc.perform(get(page).header("token", other)).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(post(reset + "?shopId=2").header("token", other)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(post(reset).header("token", staff)).andExpect(status().isForbidden());
        mvc.perform(post("/admin/merchant/staff/" + ownerId + "/reset-password").header("token", owner))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(post(owners + "/" + id + "/reset-password").header("token", platform))
                .andExpect(jsonPath("$.code").value(0));
        String orders = "/admin/order/statistics";
        mvc.perform(get(orders).header("token", staff)).andExpect(status().isForbidden());
        String grant = "{\"permissions\":[\"ORDERS\"]}";
        mvc.perform(put(permissions).header("token", staff).contentType("application/json").content(grant))
                .andExpect(status().isForbidden());
        mvc.perform(put(permissions).header("token", owner).contentType("application/json").content(grant))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(orders).header("token", staff)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/admin/merchant/stock").header("token", staff)).andExpect(status().isForbidden());
        mvc.perform(put(permissions).header("token", owner).contentType("application/json")
                .content("{\"permissions\":[]}")).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(orders).header("token", staff)).andExpect(status().isForbidden());
        staff = resetAndLogin(reset, owner, staff, "sales63");
        mvc.perform(put(permissions).header("token", owner).contentType("application/json")
                .content("""
                        {"permissions":["ORDER_PROCESS","STOCK_EDIT","DASHBOARD"]}
                        """)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(orders).header("token", staff)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/admin/merchant/stock").header("token", staff)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/admin/workspace/businessData").header("token", staff)).andExpect(status().isForbidden());
        mvc.perform(get("/admin/workspace/overview").header("token", staff))
                .andExpect(jsonPath("$.data.business").doesNotExist());
        for (String path : List.of("/admin/order/cancel", "/admin/order/rejection", "/admin/dish", "/admin/setmeal")) {
            mvc.perform(put(path).header("token", staff).contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden());
        }
        // 有接单与菜单权限的员工也不能读取或修改店长经营配置。
        mvc.perform(get("/admin/merchant/settings").header("token", staff)).andExpect(status().isForbidden());
        mvc.perform(put("/admin/merchant/settings").header("token", staff)
                .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(get("/admin/audit").header("token", staff)).andExpect(status().isForbidden());
        // 只读岗位可以看订单和菜单，不能执行任何处理、调价、调库存或日志管理。
        mvc.perform(put(permissions).header("token", owner).contentType("application/json")
                .content("""
                        {"permissions":["ORDER_VIEW","CATALOG_VIEW"]}
                        """)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(orders).header("token", staff)).andExpect(jsonPath("$.code").value(1));
        // 普通员工不能审核退款，店长和平台入口互斥。
        mvc.perform(get("/admin/refunds").header("token", staff)).andExpect(status().isForbidden());
        mvc.perform(post("/admin/refunds/1/decision").header("token", staff).contentType("application/json")
                .content("{}")).andExpect(status().isForbidden());
        mvc.perform(get("/admin/platform/refunds").header("token", owner)).andExpect(status().isForbidden());
        mvc.perform(get("/admin/refunds").header("token", platform)).andExpect(status().isForbidden());
        // 订单只读岗位无权查看预算或新建活动。
        mvc.perform(get("/admin/campaigns").header("token", staff)).andExpect(status().isForbidden());
        mvc.perform(post("/admin/campaigns").header("token", staff).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        // 订单只读权限不会授予商家公开回复能力。
        mvc.perform(get("/admin/order-reviews").header("token", staff)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(post("/admin/order-reviews/1/reply").header("token", staff)
                .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(get("/admin/dish/page?page=1&pageSize=5").header("token", staff))
                .andExpect(jsonPath("$.code").value(1));
        for (String path : List.of("/admin/order/confirm", "/admin/order/delivery/1", "/admin/order/complete/1",
                "/admin/merchant/stock", "/admin/dish", "/admin/category")) {
            mvc.perform(put(path).header("token", staff).contentType("application/json").content("{}"))
                    .andExpect(status().isForbidden());
        }
        String revoke = "/admin/merchant/staff/" + id + "/revoke";
        mvc.perform(post(revoke).header("token", other)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(post(revoke).header("token", owner)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(orders).header("token", staff)).andExpect(status().isUnauthorized());
        String audit = "/admin/audit?shopId=2&actor=shop2&action=REVOKE";
        mvc.perform(get(audit).header("token", other)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get(audit + "&from=2000-01-01&to=2099-12-31").header("token", owner))
                .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.records[0].occurredAt").isString());
        mvc.perform(get(audit + "&to=2000-01-01").header("token", owner)).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(audit + "&from=2030-01-01&to=2020-01-01").header("token", owner))
                .andExpect(jsonPath("$.msg").value(com.ease2k.life.merchant.constant.AuditMessageConstant.FILTER));
        mvc.perform(get(audit).header("token", platform)).andExpect(jsonPath("$.data.records[0].targetId").value(String.valueOf(id)));
        mvc.perform(post(target + "/revoke").header("token", platform)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/admin/employee/me").header("token", owner)).andExpect(status().isUnauthorized());
    }

    /**
     * 校验重置响应禁止缓存，旧会话失效，新密码可登录。
     * @param path 重置入口
     * @param operator 操作人令牌
     * @param previous 旧令牌
     * @param username 被重置的账号
     * @return 新会话令牌
     * @throws Exception 模拟请求失败
     */
    private String resetAndLogin(String path, String operator, String previous, String username) throws Exception {
        var response = mvc.perform(post(path).header("token", operator)).andExpect(jsonPath("$.code").value(1))
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse();
        mvc.perform(get("/admin/employee/me").header("token", previous)).andExpect(status().isUnauthorized());
        String password = new JsonMapper().readTree(response.getContentAsByteArray()).get("data").get("initialPassword").asString();
        return signInEmployee(username, password);
    }

    /**
     * 模拟连续错误登录，验证失败计数不会被异常回滚，锁定时正确密码也不能进入。
     * @throws Exception 登录请求失败
     */
    @Test
    void failedLoginsLockAccount() throws Exception {
        MerchantScope.within(25, () -> takeout.update("INSERT INTO employee(username,name,password) "
                + "VALUES('lock64','锁定测试','temporary')"));
        String login = "/admin/employee/login";
        for (int i = 0; i < 5; i++) {
            mvc.perform(post(login).contentType("application/json").content("""
                    {"username":"lock64","password":"wrong"}
                    """)).andExpect(jsonPath("$.code").value(0));
        }
        mvc.perform(post(login).contentType("application/json").content("""
                {"username":"lock64","password":"temporary"}
                """)).andExpect(jsonPath("$.msg").value(com.ease2k.life.merchant.constant.MerchantAccountMessageConstant.LOCKED));
        takeout.update("UPDATE life_account_security SET locked_until=NOW()-INTERVAL 1 SECOND WHERE employee_id="
                + "(SELECT id FROM life_employee WHERE username='lock64')");
        signInEmployee("lock64", "temporary");
        assertThat(takeout.queryForObject("SELECT COUNT(*) FROM life_account_security s JOIN life_employee e "
                + "ON e.id=s.employee_id WHERE username='lock64' AND failures=0 AND last_login IS NOT NULL "
                + "AND last_ip IS NOT NULL", Long.class)).isOne();
    }

    /**
     * 在隔离库内模拟调价及已支付订单退款，状态和审计需共同回滚。
     */
    @Test
    void auditRollsBackWithBusiness() {
        String count = "SELECT COUNT(*) FROM life_audit WHERE merchant_id=25 "
                + "AND action IN ('DISH_PRICE','SETMEAL_PRICE','REFUND')";
        long before = takeout.queryForObject(count, Long.class);
        MerchantScope.within(25, () -> new TransactionTemplate(takeoutManager).execute(tx -> {
            takeout.update("UPDATE dish SET price=price+1 WHERE id=1");
            takeout.update("UPDATE setmeal SET price=price+1 WHERE id=1");
            takeout.update("INSERT INTO orders(number,status,user_id,address_book_id,order_time,amount,pay_status)"
                    + " VALUES('audit-refund',2,1,1,NOW(),8,1)");
            takeout.update("UPDATE orders SET status=6,pay_status=2 WHERE number='audit-refund'");
            takeout.update("UPDATE orders SET status=6,pay_status=2 WHERE number='audit-refund'");
            assertThat(takeout.queryForObject(count, Long.class)).isEqualTo(before + 3);
            tx.setRollbackOnly();
            return null;
        }));
        assertThat(takeout.queryForObject(count, Long.class)).isEqualTo(before);
    }

    /**
     * 最后新增第四号店，避免改变双店基线用例的门店和审计计数。
     * @param port 仅绑定回环地址的临时服务端口
     * @throws Exception 开店、认证或履约请求失败
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 1)
    void fulfilment(@org.springframework.beans.factory.annotation.Value("${local.server.port}") int port) throws Exception {
        String email = "delivery@example.com";
        redis.opsForValue().set(RedisConstants.EMAIL_CODE_KEY + emailHmac.digest(email), "123456",
                RedisConstants.EMAIL_CODE_TTL);
        try (var http = java.net.http.HttpClient.newBuilder().cookieHandler(new java.net.CookieManager())
                .connectTimeout(java.time.Duration.ofSeconds(5)).build()) {
            var flow = new FulfilmentFlow(http, port, takeout);
            String platform = employee("life_platform");
            String password = flow.open(platform);
            flow.run(signInEmployee("shop4", password), platform, email, employee("admin"), login("campaign@example.com"));
            // 已完成实付 24 元，部分退款 3.25 元，平台和门店按原订单日统计净额。
            var begin = java.time.LocalDateTime.of(2020, 1, 1, 0, 0);
            var end = begin.plusYears(80);
            assertThat(MerchantScope.within(4, () -> orderMapper.businessSummary(begin, end)).turnover())
                    .isEqualByComparingTo("20.75");
            assertThat(MerchantScope.within(4, () -> orderMapper.dailyOrders(begin, end)).stream()
                    .map(com.ease2k.life.takeout.mapper.OrderMapper.DailyOrder::turnover)
                    .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add)).isEqualByComparingTo("20.75");
            // 用独立报表核对全平台分值，退款不减少完成单数。
            var expected = platformShops.performance(30).stream().map(PlatformShopService.Performance::turnover)
                    .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
            mvc.perform(get("/admin/platform/analytics/takeout?range=LAST_30_DAYS").header("token", platform))
                    .andExpect(jsonPath("$.data.metrics.netFen").value(expected.movePointRight(2).intValueExact()));
            assertThat(platformShops.performance(7)).filteredOn(row -> row.id() == 4).singleElement()
                    .satisfies(row -> assertThat(row.turnover()).isEqualByComparingTo("20.75"));
        }
    }

    /**
     * 在两家店的真实下单流程后核对消息落库、经营统计和异常重投。
     * @param context 当前测试容器，默认模式不应注册消息发布服务
     * @throws Exception 并发消费任务失败或超时
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE)
    void messaging(@Autowired org.springframework.context.ApplicationContext context) throws Exception {
        if (!"dev,mq".equals(System.getProperty("life.test.profiles"))) {
            assertThat(context.getBeansOfType(OutboxService.class)).isEmpty();
            return;
        }
        var stats = context.getBean(RealtimeStatsService.class);
        var events = context.getBean(OrderEventConsumers.class);
        var outbox = context.getBean(OutboxService.class);
        var messages = context.getBean(OrderMessages.class);
        // 模拟中间件恢复后才投递的超时任务，不能重新等待十五分钟。
        MerchantScope.within(25L, () -> new TransactionTemplate(takeoutManager).execute(status -> {
            takeout.update("INSERT INTO orders(number,status,user_id,address_book_id,order_time,amount,pay_status)"
                    + " VALUES('p12-delay',1,1,1,UTC_TIMESTAMP()+INTERVAL 7 HOUR,8,0)");
            Long id = takeout.queryForObject("SELECT id FROM orders WHERE number='p12-delay'", Long.class);
            messages.created(orderMapper.findById(id));
            takeout.update("INSERT INTO orders(number,status,user_id,address_book_id,order_time,amount,pay_status,delivery_status)"
                    + " VALUES('p12-delivery',4,1,1,NOW()-INTERVAL 2 DAY,8,1,1)");
            return id;
        }));
        // 重复触发配送补偿，第二次不能再次产生完成事件。
        orderTask.processOverdueDeliveryOrders();
        orderTask.processOverdueDeliveryOrders();
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(30)).untilAsserted(() -> {
            assertThat(takeout.queryForObject("SELECT COUNT(*) FROM message_outbox WHERE status<>2", Long.class)).isZero();
            assertThat(takeout.queryForObject("SELECT COUNT(*) FROM message_consume_record"
                    + " WHERE consumer_group='life.ease.order.payment.check'", Long.class)).isPositive();
            assertThat(takeout.queryForObject("SELECT COUNT(*) FROM message_consume_record"
                    + " WHERE consumer_group='life.ease.order.notice.new'", Long.class)).isEqualTo(3);
            assertThat(takeout.queryForObject("SELECT COUNT(*) FROM order_event_history h JOIN life_orders o"
                    + " ON o.id=h.order_id WHERE o.number='p12-delay' AND o.status=6 AND h.event_type='ORDER_CANCELLED'",
                    Long.class)).isOne();
            assertThat(takeout.queryForList("SELECT COUNT(*) FROM order_event_history h JOIN life_orders o"
                    + " ON o.id=h.order_id WHERE o.merchant_id IN (2,4) GROUP BY o.merchant_id ORDER BY o.merchant_id",
                    Long.class)).containsExactly(5L, 8L);
            assertThat(takeout.queryForObject("SELECT COUNT(*) FROM order_event_history h JOIN life_orders o"
                    + " ON o.id=h.order_id WHERE o.number='p12-delivery' AND o.status=5 AND h.event_type='ORDER_COMPLETED'",
                    Long.class)).isOne();
            var cancelled = MerchantScope.within(2, stats::today);
            assertThat(cancelled.createdOrders()).isEqualTo(2);
            assertThat(cancelled.cancelledOrders()).isEqualTo(2);
            assertThat(cancelled.turnoverFen()).isZero();
            var completed = MerchantScope.within(4, stats::today);
            assertThat(completed.createdOrders()).isEqualTo(2);
            assertThat(completed.cancelledOrders()).isOne();
            assertThat(completed.turnoverFen()).isEqualTo(2400);
            assertThat(completed.topSales()).hasSize(1);
        });
        assertThat(takeout.queryForObject("SELECT COUNT(*) FROM message_outbox m JOIN life_orders o"
                + " ON o.id=m.aggregate_id WHERE NOT (m.payload->>'$.payload.merchantId' <=> CAST(o.merchant_id AS CHAR))"
                + " OR m.destination NOT IN ('life.order-events','life.ease.order')", Long.class)).isZero();
        String body = takeout.queryForObject("SELECT payload FROM message_outbox WHERE message_type='ORDER_COMPLETED'"
                + " AND payload->>'$.payload.merchantId'='4'", String.class);
        var timeline = context.getBean(com.ease2k.life.takeout.mapper.OrderEventMapper.class);
        Long completedId = Long.valueOf(context.getBean(JsonMapper.class).readTree(body).get("aggregateId").asString());
        assertThat(MerchantScope.within(4, () -> timeline.listByOrderId(completedId))).hasSize(5);
        assertThat(MerchantScope.within(2, () -> timeline.listByOrderId(completedId))).isEmpty();
        events.history(body);
        events.statistics(body);
        assertThat(MerchantScope.within(4, stats::today).turnoverFen()).isEqualTo(2400);
        assertThat(takeout.queryForObject("SELECT COUNT(*) FROM order_event_history WHERE event_type='ORDER_COMPLETED'"
                + " AND payload->>'$.merchantId'='4'", Long.class)).isOne();

        // 先校验归属再去重，即使消息编号已处理也不能接受错店载荷。
        var invalid = context.getBean(JsonMapper.class).readTree(body).asObject();
        invalid.get("payload").asObject().put("merchantId", "2");
        assertThatThrownBy(() -> events.history(invalid.toString())).isInstanceOf(IllegalArgumentException.class);
        invalid.get("payload").asObject().remove("merchantId");
        assertThatThrownBy(() -> events.statistics(invalid.toString())).isInstanceOf(IllegalArgumentException.class);
        MerchantScope.within(2, () -> {
            assertThatThrownBy(() -> outbox.consume("probe", body, event -> {
                assertThat(takeout.queryForObject("SELECT @life_shop", Long.class)).isEqualTo(4);
                throw new IllegalStateException("模拟消费失败");
            })).isInstanceOf(IllegalStateException.class).hasMessage("模拟消费失败");
            assertThat(MerchantScope.current()).isEqualTo(2);
            assertThat(outbox.consume("probe", body, event -> assertThat(MerchantScope.current()).isEqualTo(4))).isTrue();
            assertThat(outbox.consume("probe", body, event -> { throw new AssertionError(); })).isFalse();
            return MerchantScope.current();
        });
        // 同组并发重投同一条真实消息，唯一键必须在业务回调前拦住重复请求。
        var barrier = new java.util.concurrent.CyclicBarrier(8);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(8)) {
            var attempts = new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
            for (int i = 0; i < 8; i++) {
                attempts.add(pool.submit(() -> {
                    barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    boolean accepted = outbox.consume("parallel-probe", body, event -> {
                        assertThat(MerchantScope.current()).isEqualTo(4);
                        calls.incrementAndGet();
                    });
                    assertThat(MerchantScope.current()).isNull();
                    return accepted;
                }));
            }
            int successes = 0;
            for (var attempt : attempts) {
                if (attempt.get(15, java.util.concurrent.TimeUnit.SECONDS)) successes++;
            }
            assertThat(successes).isOne();
            assertThat(calls.get()).isOne();
        }
        // 错店通知经过真实交换机后应被拒绝并路由到 Life 失败队列。
        var rabbit = new org.springframework.amqp.rabbit.core.RabbitTemplate(
                context.getBean(org.springframework.amqp.rabbit.connection.CachingConnectionFactory.class));
        String wrongShop = takeout.queryForObject("SELECT JSON_SET(payload,'$.payload.merchantId','2')"
                + " FROM message_outbox WHERE message_type='notice.new' AND payload->>'$.payload.merchantId'='4' LIMIT 1",
                String.class);
        rabbit.convertAndSend("life.ease.order", "notice.new", wrongShop);
        assertThat(rabbit.receiveAndConvert("life.ease.order.failed", 10000)).isEqualTo(wrongShop);
        assertThat(MerchantScope.current()).isNull();
    }

    /**
     * 使用两名真实登录用户验证隔离、重复写入、历史淘汰以及匿名附近查询。
     * @param source 临时点评库
     * @throws Exception 模拟 HTTP 请求失败
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 2)
    void shopLibrary(@Autowired @Qualifier("dataSource") javax.sql.DataSource source) throws Exception {
        String favorites = "/shop-library/favorites";
        String history = "/shop-library/history";
        mvc.perform(get(favorites)).andExpect(status().isUnauthorized());
        mvc.perform(post(history + "/2")).andExpect(status().isUnauthorized());
        mvc.perform(get("/shop/of/type?typeId=0&x=114.28741&y=30.58062&radius=10"))
                .andExpect(jsonPath("$.data[0].id").value(2))
                .andExpect(jsonPath("$.data[0].distance").isNumber());
        mvc.perform(get("/shop/of/type?typeId=0&x=114&y=30&radius=10001"))
                .andExpect(jsonPath("$.success").value(false));

        String a = login("library-a@example.com");
        String b = login("library-b@example.com");
        for (int i = 0; i < 2; i++) {
            mvc.perform(put(favorites + "/2").header("authorization", a)).andExpect(jsonPath("$.success").value(true));
        }
        mvc.perform(put(favorites + "/999999").header("authorization", a))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value(com.ease2k.life.review.constant.ShopLibraryMessageConstant.SHOP_MISSING));
        mvc.perform(delete(favorites + "/2").header("authorization", b)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(favorites + "/2").header("authorization", b)).andExpect(jsonPath("$.data").value(false));
        mvc.perform(get(favorites).header("authorization", a)).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(get(history + "?current=0").header("authorization", a)).andExpect(jsonPath("$.success").value(false));
        for (int shop : List.of(2, 1, 2)) {
            mvc.perform(post(history + "/" + shop).header("authorization", a)).andExpect(jsonPath("$.success").value(true));
        }
        mvc.perform(get(history).header("authorization", a)).andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(2));
        mvc.perform(delete(history + "/1").header("authorization", a)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(history).header("authorization", a)).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(2));
        mvc.perform(post(history + "/1").header("authorization", b)).andExpect(jsonPath("$.success").value(true));
        // 临时库补足不同商铺，检查第 101 家挤出旧记录且不动收藏。
        var db = new JdbcTemplate(source);
        for (int id = 1001; id <= 1100; id++) {
            db.update("INSERT INTO tb_shop(id,name,type_id,images,address,x,y,sold,comments,score) VALUES(?, ?,1,'','',0,0,0,0,40)", id, "足迹测试" + id);
            mvc.perform(post(history + "/" + id).header("authorization", a)).andExpect(jsonPath("$.success").value(true));
        }
        mvc.perform(get(history + "?current=10").header("authorization", a))
                .andExpect(jsonPath("$.data[9].id").value(1001));
        // 满额时并发访问两家新店，最新两条都应留下，列表仍不超过十页。
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start = new java.util.concurrent.CyclicBarrier(2);
            var tasks = List.of(1, 2).stream().map(id -> pool.submit(() -> {
                start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return mvc.perform(post(history + "/" + id).header("authorization", a))
                        .andExpect(jsonPath("$.success").value(true)).andReturn();
            })).toList();
            for (var task : tasks) task.get(10, java.util.concurrent.TimeUnit.SECONDS);
        }
        mvc.perform(get(history).header("authorization", a))
                .andExpect(jsonPath("$.data[0:2].id", org.hamcrest.Matchers.containsInAnyOrder(1, 2)));
        mvc.perform(get(history + "?current=11").header("authorization", a)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(delete(history).header("authorization", a)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(history).header("authorization", a)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get(history).header("authorization", b)).andExpect(jsonPath("$.data[0].id").value(1));
        mvc.perform(get(favorites + "/2").header("authorization", a)).andExpect(jsonPath("$.data").value(true));
        mvc.perform(delete(favorites + "/2").header("authorization", a)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(favorites).header("authorization", a)).andExpect(jsonPath("$.data.length()").value(0));
        checkFavoriteGroups(a, b);
    }

    /**
     * 在前面创建的临时商铺上验证跨页分类、账号隔离及两种级联清理。
     * @param a 分类所有者的登录凭据
     * @param b 另一名用户的登录凭据
     * @throws Exception 模拟请求失败
     */
    private void checkFavoriteGroups(String a, String b) throws Exception {
        String groups = "/shop-library/groups";
        String favorites = "/shop-library/favorites";
        String auth = "authorization";
        String name = "{\"name\":\" 周末 \"}";
        mvc.perform(get(groups)).andExpect(status().isUnauthorized());
        mvc.perform(post(groups).header(auth, a).contentType("application/json").content(name))
                .andExpect(jsonPath("$.success").value(true));
        var response = mvc.perform(get(groups).header(auth, a)).andExpect(jsonPath("$.data[0].name").value("周末"))
                .andReturn().getResponse();
        long id = new JsonMapper().readTree(response.getContentAsByteArray()).get("data").get(0).get("id").asLong();
        for (String invalid : List.of(name, "{\"name\":\"未分类\"}", "{\"name\":\" \"}")) {
            mvc.perform(post(groups).header(auth, a).contentType("application/json").content(invalid))
                    .andExpect(jsonPath("$.success").value(false));
        }
        String group = groups + "/" + id;
        String filtered = favorites + "?groupId=" + id;
        mvc.perform(put(group).header(auth, a).contentType("application/json").content("{\"name\":\"午餐\"}"))
                .andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(groups).header(auth, a)).andExpect(jsonPath("$.data[0].name").value("午餐"));
        mvc.perform(get(groups).header(auth, b)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(put(group).header(auth, b).contentType("application/json").content(name))
                .andExpect(jsonPath("$.success").value(false));
        mvc.perform(delete(group).header(auth, b)).andExpect(jsonPath("$.success").value(false));
        String move = favorites + "/1001/group/";
        mvc.perform(put(move + id).header(auth, a)).andExpect(jsonPath("$.success").value(false));
        mvc.perform(put(favorites + "/1001").header(auth, b)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(put(move + id).header(auth, b)).andExpect(jsonPath("$.success").value(false));
        for (int shop = 1001; shop <= 1011; shop++) {
            mvc.perform(put(favorites + "/" + shop).header(auth, a)).andExpect(jsonPath("$.success").value(true));
            mvc.perform(put(favorites + "/" + shop + "/group/" + id).header(auth, a))
                    .andExpect(jsonPath("$.success").value(true));
        }
        mvc.perform(get(filtered).header(auth, b)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get(filtered + "&current=2").header(auth, a))
                .andExpect(jsonPath("$.data[0].id").value(1001)).andExpect(jsonPath("$.data[0].groupId").value((int) id));
        mvc.perform(put(move + "0").header(auth, a)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(favorites + "?groupId=0").header(auth, a)).andExpect(jsonPath("$.data[0].id").value(1001));
        mvc.perform(put(move + id).header(auth, a)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(delete(favorites + "/1001").header(auth, a)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(put(favorites + "/1001").header(auth, a)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(favorites + "?groupId=0").header(auth, a)).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(delete(group).header(auth, a)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(filtered).header(auth, a)).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get(favorites + "?groupId=0&current=2").header(auth, a)).andExpect(jsonPath("$.data.length()").value(1));
    }

    /**
     * 在可回滚的外卖事务中模拟两个账号，验证本人限制、店长全退和平台驳回终态。
     * @param refunds 经事务代理的售后服务
     */
    @Test
    void refundOutcomes(@Autowired OrderRefunds refunds) {
        MerchantScope.within(25, () -> new TransactionTemplate(takeoutManager).execute(tx -> {
            tx.setRollbackOnly();
            try {
                for (String number : List.of("p25-full", "p25-closed")) {
                    takeout.update("""
                            INSERT INTO orders(number,status,user_id,address_book_id,order_time,amount,pay_method,pay_status)
                            VALUES(?,5,1,1,NOW(),12.34,3,1)
                            """, number);
                    long id = takeout.queryForObject("SELECT id FROM orders WHERE number=?", Long.class, number);
                    BaseContext.setCurrentId(2L);
                    assertThatThrownBy(() -> refunds.mine(id)).isInstanceOf(com.ease2k.life.server.exception.OrderRefundException.class);
                    BaseContext.setCurrentId(1L);
                    refunds.apply(id, new OrderRefunds.Application("12.34", "包装破损"));
                    boolean full = number.endsWith("full");
                    var reject = new OrderRefunds.Decision("REJECT", "未发现异常");
                    BaseContext.setCurrentId(3L);
                    refunds.decide(id, full ? new OrderRefunds.Decision("APPROVE", "同意全退") : reject, false);
                    if (!full) {
                        BaseContext.setCurrentId(1L);
                        refunds.appeal(id, "请复核");
                        BaseContext.setCurrentId(4L);
                        refunds.decide(id, reject, true);
                    }
                    BaseContext.setCurrentId(1L);
                    assertThat(refunds.mine(id)).containsEntry("state", full ? "REFUNDED" : "CLOSED");
                    assertThatThrownBy(() -> refunds.appeal(id, "再次申诉"))
                            .isInstanceOf(com.ease2k.life.server.exception.OrderRefundException.class);
                }
            } finally {
                BaseContext.removeCurrentId();
            }
            return true;
        }));
    }

    /**
     * 用两个点评用户和真实平台会话验证申请隔离、审批回滚和并发开通。
     * @throws Exception 请求或并发任务失败
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 3)
    void onboarding() throws Exception {
        String mine = "/merchant-applications";
        String queue = "/admin/platform/applications";
        String a = login("p27a@example.com");
        String b = login("p27b@example.com");
        String admin = employee("life_platform");
        String owner = employee("shop2");
        String form = """
                {"contact":"测试申请人","phone":"13800000000","statement":"我是门店负责人"}
                """;
        mvc.perform(get(mine)).andExpect(status().isUnauthorized());
        mvc.perform(post(mine + "/5").contentType("application/json").content(form)).andExpect(status().isUnauthorized());
        mvc.perform(get(queue).header("token", owner)).andExpect(status().isForbidden());
        mvc.perform(post(queue + "/1/decision").header("token", owner).contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(mine + "/2").header("authorization", a).contentType("application/json").content(form))
                .andExpect(jsonPath("$.success").value(false));
        mvc.perform(post(mine + "/5").header("authorization", a).contentType("application/json").content("{}"))
                .andExpect(jsonPath("$.success").value(false));
        for (boolean first : List.of(true, false)) {
            mvc.perform(post(mine + "/5").header("authorization", a).contentType("application/json").content(form))
                    .andExpect(jsonPath("$.success").value(first));
        }
        mvc.perform(get(mine).header("authorization", b)).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(queue).header("token", admin)).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.records[0].phone").value("13800000000"));
        String last = "SELECT MAX(id) FROM life_merchant_application WHERE shop_id=5";
        String reject = queue + "/" + takeout.queryForObject(last, Long.class) + "/decision";
        mvc.perform(post(reject).header("token", admin).contentType("application/json").content("""
                {"decision":"REJECT","note":"请补充说明"}
                """)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(mine + "?shop=5").header("authorization", a))
                .andExpect(jsonPath("$.data.records[0].note").value("请补充说明"))
                .andExpect(jsonPath("$.data.records[0].phone").doesNotExist());
        for (String user : List.of(b, a)) {
            mvc.perform(post(mine + "/5").header("authorization", user).contentType("application/json").content(form))
                    .andExpect(jsonPath("$.success").value(true));
        }
        String approve = queue + "/" + takeout.queryForObject(last, Long.class) + "/decision";
        String decision = """
                {"decision":"APPROVE","username":"owner27","note":"已核验经营权"}
                """;
        // 模拟审核时地址已变化，不能按过期快照开通。还原临时库资料后继续测试。
        long pending = takeout.queryForObject(last, Long.class);
        String address = shops.selectById(5L).getAddress();
        takeout.update("UPDATE life_merchant_application SET address='历史地址' WHERE id=?", pending);
        mvc.perform(post(approve).header("token", admin).contentType("application/json").content(decision))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value(com.ease2k.life.merchant.constant.OnboardingMessageConstant.SNAPSHOT));
        takeout.update("UPDATE life_merchant_application SET address=? WHERE id=?", address, pending);
        // 店长账号冲突必须一并回滚审核、日志和商户创建。
        mvc.perform(post(approve).header("token", admin).contentType("application/json")
                .content(decision.replace("owner27", "shop2"))).andExpect(jsonPath("$.code").value(0));
        assertThat(takeout.queryForObject("SELECT COUNT(*) FROM life_merchant WHERE shop_id=5", Long.class)).isZero();
        mvc.perform(get(queue + "?pageSize=1").header("token", admin)).andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records.length()").value(1));
        // 两个请求同时审批同一条申请，仅一个能获得密码。
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start = new java.util.concurrent.CyclicBarrier(2);
            var tasks = List.of(1, 2).stream().map(i -> pool.submit(() -> {
                start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                var response = mvc.perform(post(approve).header("token", admin).contentType("application/json")
                        .content(decision)).andExpect(status().isOk()).andReturn().getResponse();
                var result = new JsonMapper().readTree(response.getContentAsByteArray());
                if (result.get("code").asInt() == 0) return "";
                assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
                return result.get("data").get("initialPassword").asString();
            })).toList();
            var passwords = new java.util.ArrayList<String>();
            for (var task : tasks) passwords.add(task.get(15, java.util.concurrent.TimeUnit.SECONDS));
            assertThat(passwords).filteredOn(value -> !value.isEmpty()).hasSize(1);
            String token = signInEmployee("owner27", String.join("", passwords));
            mvc.perform(get("/admin/merchant/current").header("token", token)).andExpect(jsonPath("$.data.id").value(5));
        }
        mvc.perform(get(mine).header("authorization", a)).andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records[0].state").value("APPROVED"))
                .andExpect(jsonPath("$.data.records[0].username").value("owner27"))
                .andExpect(jsonPath("$.data.records[0].initialPassword").doesNotExist());
        mvc.perform(get(mine).header("authorization", b)).andExpect(jsonPath("$.data.records[0].state").value("CLOSED"))
                .andExpect(jsonPath("$.data.records[0].username").doesNotExist());
        mvc.perform(post(approve).header("token", admin).contentType("application/json").content(decision))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(get(queue).header("token", admin)).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(queue + "?state=CLOSED").header("token", admin))
                .andExpect(jsonPath("$.data.total").value(1));
        // 停用不删除店长和历史审批，不允许借新申请重新开通。
        mvc.perform(put("/admin/platform/shops/5/takeout").header("token", admin).contentType("application/json")
                .content("{\"enabled\":false}")).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(mine + "?shop=5").header("authorization", a))
                .andExpect(jsonPath("$.data.registered").value(true));
        mvc.perform(post(mine + "/5").header("authorization", b).contentType("application/json").content(form))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value(com.ease2k.life.merchant.constant.OnboardingMessageConstant.SHOP));
        assertThat(takeout.queryForObject("SELECT COUNT(*) FROM life_audit WHERE merchant_id=5 AND actor_id IS NOT NULL "
                + "AND action='ONBOARD_APPROVE'", Long.class)).isOne();
    }

    /**
     * 用真实种子商铺验证跨字段检索、按城市及预算过滤、排序与分页边界。
     * @throws Exception 模拟检索请求失败
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 5)
    void discoverySearch() throws Exception {
        String search = "/shop/of/search";
        mvc.perform(get(search).param("q", "  江汉路　ktv  ").param("city", "武汉市").param("typeId", "2"))
                .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(11));
        mvc.perform(get(search).param("q", "前进五路 美食").param("budget", "13"))
                .andExpect(jsonPath("$.data[0].id").value(2));
        mvc.perform(get(search).param("q", "前进五路").param("budget", "12")).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get(search).param("q", "%_")).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get(search).param("q", "热干面").param("city", "天津")).andExpect(jsonPath("$.data").isEmpty());
        // 三种排序在同一组商铺中应选出不同首项，店名命中优先于商圈命中。
        String food = search + "?typeId=1&city=武汉&sort=";
        mvc.perform(get(food + "PRICE")).andExpect(jsonPath("$.data[0].id").value(2));
        mvc.perform(get(food + "SALES")).andExpect(jsonPath("$.data[0].id").value(5));
        mvc.perform(get(food + "RATING")).andExpect(jsonPath("$.data[0].id").value(4));
        mvc.perform(get(search).param("q", "汉口").param("typeId", "1")).andExpect(jsonPath("$.data[0].id").value(3));
        for (String invalid : List.of("current=0", "budget=-1", "typeId=-1", "sort=BAD")) {
            mvc.perform(get(search + "?" + invalid)).andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.errorMsg").value(com.ease2k.life.review.constant.ShopDiscoveryMessageConstant.FILTER));
        }
        mvc.perform(get(search).param("q", "一 二 三 四 五 六 七"))
                .andExpect(jsonPath("$.errorMsg").value(com.ease2k.life.review.constant.ShopDiscoveryMessageConstant.KEYWORDS));
        var ids = new java.util.HashSet<Long>();
        for (int page : List.of(1, 2)) {
            var response = mvc.perform(get(search).param("current", Integer.toString(page)))
                    .andExpect(jsonPath("$.data.length()").value(10)).andReturn().getResponse();
            new JsonMapper().readTree(response.getContentAsByteArray()).get("data")
                    .forEach(row -> assertThat(ids.add(row.get("id").asLong())).isTrue());
        }
    }

    /**
     * 两个点评账号依次操作收藏和历史，验证推荐权重、冷启动、主动关闭及清除后的恢复。
     * @throws Exception 模拟会话请求失败
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 4)
    void personalizedShops() throws Exception {
        String path = "/shop/of/recommendations?city=武汉";
        String first = login("picks-a@example.com");
        String second = login("picks-b@example.com");
        String favorite = "/shop-library/favorites/11";
        String visits = "/shop-library/history";
        var guest = mvc.perform(get(path)).andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("$.data.length()").value(5)).andExpect(jsonPath("$.data[0].reason").value("综合口碑"))
                .andReturn().getResponse().getContentAsByteArray();
        mvc.perform(put(favorite).header("authorization", first)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(post(visits + "/2").header("authorization", first)).andExpect(jsonPath("$.success").value(true));
        // 收藏 KTV 优先于看过的餐馆，避免直接重复展示原店。
        mvc.perform(get(path).header("authorization", first)).andExpect(jsonPath("$.data[0].id").value(10))
                .andExpect(jsonPath("$.data[0].reason").value("与你收藏的店同类"))
                .andExpect(jsonPath("$.data[*].city", org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is("武汉"))));
        mvc.perform(get(path + "&personal=false").header("authorization", first)).andExpect(content().bytes(guest));
        mvc.perform(get(path + "&user=1").header("authorization", second)).andExpect(content().bytes(guest));
        mvc.perform(delete(favorite).header("authorization", first)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(path).header("authorization", first)).andExpect(jsonPath("$.data[0].typeId").value(1))
                .andExpect(jsonPath("$.data[0].reason").value("与你浏览的店同类"));
        mvc.perform(delete(visits).header("authorization", first)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(path).header("authorization", first)).andExpect(content().bytes(guest));
    }
    /**
     * 隔离库中两名骑手竞争，手动触发扫描验证区域、拒单、超时、权限、履约和并发容量。
     * @param scheduler 与生产定时任务共用的扫描入口
     * @throws Exception 模拟接口或并发执行失败
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 6)
    void riderDispatch(@Autowired DispatchScheduler scheduler) throws Exception {
        String owner = employee("admin");
        String other = employee("shop2");
        var user = enter(login("rider29@example.com"), true);
        long uid = Long.parseLong(user.header.substring(5, user.header.indexOf('.')));
        takeout.update("INSERT INTO address_book(id,user_id,district_code) VALUES(29001,?,'420111')", uid);
        String api = "/admin/dispatch";
        String desk = api + "/mine";
        var riders = new java.util.ArrayList<String>();
        var ids = new java.util.ArrayList<Long>();
        for (String name : List.of("rider29a","rider29b")) {
            MerchantScope.within(25, () -> takeout.update("INSERT INTO employee(username,name,password) VALUES(?,?,'')", name, name));
            long id = takeout.queryForObject("SELECT id FROM life_employee WHERE username=?", Long.class, name);
            String token = employee(name);
            // 骑手资格由当前店长分配，只能查询本人，客户端传入的编号无效。
            String access = "/admin/employee/rider-access";
            mvc.perform(get(access).header("token", token)).andExpect(jsonPath("$.data").value(false));
            String config = api + "/riders/" + id;
            String body = "{\"district\":\"" + (ids.isEmpty() ? "" : "420111") + "\",\"capacity\":1}";
            mvc.perform(put(config).header("token", other).contentType("application/json").content(body))
                    .andExpect(jsonPath("$.code").value(0));
            mvc.perform(put(config).header("token", owner).contentType("application/json").content(body))
                    .andExpect(jsonPath("$.code").value(1));
            // 模拟已分配资格但尚未完成首次改密，只能核验本人身份。
            takeout.update("UPDATE life_account_security SET must_change=1 WHERE employee_id=?", id);
            mvc.perform(get(access).header("token", token)).andExpect(jsonPath("$.data").value(true));
            mvc.perform(get(desk).header("token", token)).andExpect(status().isForbidden());
            takeout.update("UPDATE life_account_security SET must_change=0 WHERE employee_id=?", id);
            mvc.perform(get(access).param("employee", Long.toString(id)).header("token", other))
                    .andExpect(jsonPath("$.data").value(false));
            mvc.perform(put(desk + "?online=true").header("token", token)).andExpect(jsonPath("$.code").value(1));
            mvc.perform(get(api).header("token", token)).andExpect(status().isForbidden());
            ids.add(id);
            riders.add(token);
        }
        long id = deliveryOrder(uid, "p29-main", 2);
        // 商家重复接单不能多建任务，也不能重置派单版本。
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(put("/admin/order/confirm").header("token", owner).contentType("application/json")
                    .content("{\"id\":" + id + "}")).andExpect(jsonPath("$.code").value(1));
        }
        takeout.update("UPDATE address_book SET district_code='420100' WHERE id=29001");
        scheduler.tick();
        mvc.perform(get(api).header("token", owner)).andExpect(jsonPath("$.data.tasks[0].name").value("rider29b"));
        mvc.perform(get(desk).header("token", riders.getLast())).andExpect(jsonPath("$.data.tasks[0].phone").doesNotExist());
        String action = desk + "/" + id + "?revision=";
        mvc.perform(put(action + "0&action=ACCEPT").header("token", riders.getLast())).andExpect(jsonPath("$.code").value(0));
        mvc.perform(put(action + "2&action=ACCEPT").header("token", riders.getFirst())).andExpect(jsonPath("$.code").value(0));
        mvc.perform(put(action + "2&action=REJECT").header("token", riders.getLast())).andExpect(jsonPath("$.code").value(1));
        String expire = "UPDATE life_delivery_task SET due_at=NOW() - INTERVAL 1 SECOND WHERE order_id=?";
        takeout.update(expire, id);
        scheduler.tick();
        takeout.update(expire, id);
        scheduler.tick();
        assertThat(takeout.queryForList("SELECT action FROM life_dispatch_log WHERE order_id=? ORDER BY revision",
                String.class, id)).containsExactly("CONFIRM","AUTO","REJECT","AUTO","TIMEOUT");
        String manual = api + "/" + id + "/assign?revision=5&rider=" + ids.getLast();
        mvc.perform(put(manual).header("token", other)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(put(manual).header("token", owner)).andExpect(jsonPath("$.code").value(1));
        String rider = riders.getLast();
        mvc.perform(put(desk + "?online=false").header("token", rider)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(put(action + "6&action=ACCEPT").header("token", rider)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(desk).header("token", rider)).andExpect(jsonPath("$.data.tasks[0].phone").value("123"));
        mvc.perform(put(action + "7&action=PICKUP").header("token", rider)).andExpect(jsonPath("$.code").value(1));
        String progress = "/user/order/" + id + "/delivery";
        var stranger = enter(login("other29@example.com"), true);
        mvc.perform(get(progress).cookie(stranger.cookie).header("authentication", stranger.header))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(get(progress).cookie(user.cookie).header("authentication", user.header))
                .andExpect(jsonPath("$.data.state").value("PICKED")).andExpect(jsonPath("$.data.name").value("rider29b"));
        mvc.perform(get(progress + "?shopId=2").cookie(user.cookie).header("authentication", user.header))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(put(action + "8&action=DELIVER").header("token", rider)).andExpect(jsonPath("$.code").value(1));
        assertThat(takeout.queryForObject("SELECT status FROM life_orders WHERE id=?", Integer.class, id)).isEqualTo(5);
        // 新地址不在专属骑手区域。两轮并发扫描只能占用一份通用运力。
        long first = deliveryOrder(uid, "p29-one", 3);
        long second = deliveryOrder(uid, "p29-two", 3);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var left = pool.submit(scheduler::tick);
            var right = pool.submit(scheduler::tick);
            left.get();
            right.get();
        }
        assertThat(takeout.queryForList("SELECT state FROM life_delivery_task WHERE order_id IN (?,?) ORDER BY order_id",
                String.class, first, second)).containsExactly("OFFERED","WAITING");
        assertThat(takeout.queryForObject("SELECT active_count FROM life_rider WHERE employee_id=?", Integer.class,
                ids.getFirst())).isOne();
        // 先回滚一次，验证任务、日志、运力和订单不会发生部分提交。
        new TransactionTemplate(takeoutManager).executeWithoutResult(tx -> {
            takeout.update("UPDATE life_orders SET status=6,pay_status=2 WHERE id=?", first);
            assertThat(takeout.queryForObject("SELECT active_count FROM life_rider WHERE employee_id=?",
                    Integer.class, ids.getFirst())).isZero();
            tx.setRollbackOnly();
        });
        assertThat(takeout.queryForObject("SELECT active_count FROM life_rider WHERE employee_id=?",
                Integer.class, ids.getFirst())).isOne();
        mvc.perform(put("/admin/order/cancel").header("token", owner).contentType("application/json")
                .content("{\"id\":" + first + ",\"cancelReason\":\"测试取消配送\"}"))
                .andExpect(jsonPath("$.code").value(1));
        assertThat(takeout.queryForObject("SELECT active_count FROM life_rider WHERE employee_id=?", Integer.class,
                ids.getFirst())).isZero();
        // 释放容量后重试第二单，自送接管必须同步撤销骑手指派。
        takeout.update(expire, second);
        scheduler.tick();
        assertThat(takeout.queryForObject("SELECT active_count FROM life_rider WHERE employee_id=?",
                Integer.class, ids.getFirst())).isOne();
        mvc.perform(put("/admin/order/delivery/" + second).header("token", owner))
                .andExpect(jsonPath("$.code").value(1));
        assertThat(takeout.queryForObject("SELECT state FROM life_delivery_task WHERE order_id=?", String.class,
                second)).isEqualTo("SELF");
        assertThat(takeout.queryForObject("SELECT active_count FROM life_rider WHERE employee_id=?",
                Integer.class, ids.getFirst())).isZero();
    }

    /**
     * 直接构造已支付的隔离数据，区县由真实下单触发器冻结。
     * @param uid 测试顾客
     * @param number 测试订单号
     * @param status 初始状态为待接单或已接单
     * @return 订单主键
     */
    private long deliveryOrder(long uid, String number, int status) {
        MerchantScope.within(25, () -> takeout.update("""
                INSERT INTO orders(number,status,user_id,address_book_id,order_time,amount,pay_status,pay_method,phone)
                VALUES(?,?,?,29001,NOW(),8,1,3,'123')
                """, number, status, uid));
        return takeout.queryForObject("SELECT id FROM life_orders WHERE number=?", Long.class, number);
    }

    /**
     * 临时商铺先预热详情与附近索引，再验证平台写入权限、快照冲突及城市迁移。
     * @throws Exception 隔离数据库或管理接口异常
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 7)
    void reviewCatalog() throws Exception {
        String platform = employee("life_platform");
        String owner = employee("admin");
        String root = "/admin/platform/catalog";
        String types = root + "/categories";
        String regions = root + "/regions";
        String json = "application/json";
        var mapper = new JsonMapper();
        mvc.perform(get(types)).andExpect(status().isUnauthorized());
        mvc.perform(post(types).header("token", owner).contentType(json).content("{}")).andExpect(status().isForbidden());
        String create = """
                {"name":"目录测试","sort":0}
                """;
        var created = mvc.perform(post(types).header("token", platform).contentType(json).content(create))
                .andExpect(jsonPath("$.code").value(1)).andReturn().getResponse();
        long type = mapper.readTree(created.getContentAsByteArray()).get("data").asLong();
        mvc.perform(post(types).header("token", platform).contentType(json).content(create))
                .andExpect(jsonPath("$.code").value(0));
        var previous = java.util.Map.of("name", "目录测试", "sort", 0, "id", type, "count", 0);
        mvc.perform(put(types + "/" + type).header("token", platform).contentType(json)
                        .content(mapper.writeValueAsBytes(java.util.Map.of("original", previous, "name", "茶馆测试", "sort", 0))))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/shop-type/list")).andExpect(jsonPath("$.data[0].name").value("茶馆测试"));
        String current = mapper.writeValueAsString(java.util.Map.of("name", "茶馆测试", "sort", 0, "id", type, "count", 0));
        Shop shop = new Shop().setTypeId(1L).setName("原店").setAddress("旧址").setImages("/wuhan.svg")
                .setCity("甲城").setArea("西区").setX(110d).setY(30d).setScore(45).setSold(12).setComments(9);
        assertThat(shopService.save(shop)).isTrue();
        // 目标城市也有同名商圈，单圈迁移必须按来源城市过滤，整市操作再一起迁走。
        Shop other = new Shop().setTypeId(1L).setName("同名商圈店").setAddress("另一街道").setImages("/wuhan.svg")
                .setCity("丙城").setArea("西区").setX(111d).setY(31d).setScore(40).setSold(0).setComments(0);
        assertThat(shopService.save(other)).isTrue();
        long id = shop.getId();
        String path = root + "/shops/" + id;
        String nearby = "/shop/of/type?x=110&y=30&radius=50&typeId=";
        try {
            mvc.perform(get("/shop/" + id)).andExpect(jsonPath("$.data.name").value("原店"));
            mvc.perform(get(nearby + "1&city=甲城")).andExpect(jsonPath("$.data[0].id").value(id));
            var response = mvc.perform(get(path).header("token", platform)).andExpect(jsonPath("$.code").value(1))
                    .andReturn().getResponse();
            var original = mapper.readTree(response.getContentAsByteArray()).get("data");
            String edit = """
                    {"original":%s,"value":{"name":"新店","typeId":%d,"city":"乙城市","area":"西区",
                    "address":"新址","images":"/wuhan.svg","openHours":"全天","x":110,"y":30,"avgPrice":29,"score":1}}
                    """.formatted(original, type);
            mvc.perform(put(path).header("token", owner).contentType(json).content(edit)).andExpect(status().isForbidden());
            mvc.perform(put(path).header("token", platform).contentType(json).content(edit.replace("/wuhan.svg", "//other")))
                    .andExpect(jsonPath("$.code").value(0));
            mvc.perform(put(path).header("token", platform).contentType(json).content(edit.replace(":110,", ":181,")))
                    .andExpect(jsonPath("$.code").value(0));
            // 平台也不能把一家店改成另一家店的名称，失败后原快照仍可正常保存。
            mvc.perform(put(path).header("token", platform).contentType(json).content(edit.replace("新店", "　同名商圈店 ")))
                    .andExpect(jsonPath("$.code").value(0)).andExpect(jsonPath("$.msg").value("该店铺名称已使用或正在审核，请更换名称"));
            mvc.perform(put(path).header("token", platform).contentType(json).content(edit)).andExpect(jsonPath("$.code").value(1));
            mvc.perform(put(path).header("token", platform).contentType(json).content(edit)).andExpect(jsonPath("$.code").value(0));
            mvc.perform(get("/shop/" + id)).andExpect(jsonPath("$.data.name").value("新店"))
                    .andExpect(jsonPath("$.data.score").value(45)).andExpect(jsonPath("$.data.sold").value(12));
            mvc.perform(get(nearby + "1&city=甲城")).andExpect(jsonPath("$.data.length()").value(0));
            mvc.perform(get(nearby + type + "&city=乙城")).andExpect(jsonPath("$.data[0].id").value(id));
            mvc.perform(get(types).header("token", platform)).andExpect(jsonPath("$.data[0].count").value(1));
            mvc.perform(delete(types + "/" + type).header("token", platform).contentType(json).content(current))
                    .andExpect(jsonPath("$.code").value(0));
            mvc.perform(get(regions).header("token", platform)).andExpect(jsonPath("$.data[?(@.city == '乙城')].area")
                    .value(org.hamcrest.Matchers.contains("西区")));
            String move = """
                    {"source":{"city":"乙城","area":"西区","count":1},"wholeCity":false,"city":"丙城","area":"北区"}
                    """;
            mvc.perform(put(regions).header("token", platform).contentType(json).content(move.replace(":1}", ":2}")))
                    .andExpect(jsonPath("$.code").value(0));
            mvc.perform(put(regions).header("token", platform).contentType(json).content(move))
                    .andExpect(jsonPath("$.code").value(1));
            mvc.perform(put(regions).header("token", platform).contentType(json).content("""
                    {"source":{"city":"丙城","area":"","count":2},"wholeCity":true,"city":"丁城"}
                    """)).andExpect(jsonPath("$.code").value(1));
            mvc.perform(get("/shop/of/cities")).andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.hasItem("丁城")));
            mvc.perform(get("/shop/" + id)).andExpect(jsonPath("$.data.city").value("丁城"))
                    .andExpect(jsonPath("$.data.area").value("北区"));
            mvc.perform(get("/shop/" + other.getId())).andExpect(jsonPath("$.data.city").value("丁城"))
                    .andExpect(jsonPath("$.data.area").value("西区")).andExpect(jsonPath("$.data.address").value("另一街道"));
            mvc.perform(get(nearby + type + "&city=丁城")).andExpect(jsonPath("$.data[0].id").value(id));
        } finally {
            shopService.removeById(id);
            shopService.removeById(other.getId());
        }
        mvc.perform(delete(types + "/" + type).header("token", platform).contentType(json).content(current))
                .andExpect(jsonPath("$.code").value(1));
    }

    /**
     * 在隔离库隐藏示例楼层和笔记，核对权限、可见计数、恢复和审核人。
     * @param source 点评测试库
     * @throws Exception 模拟请求失败
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 8)
    void moderation(@Autowired @Qualifier("dataSource") javax.sql.DataSource source) throws Exception {
        var db = new JdbcTemplate(source);
        // 即使旧笔记仍留在收件箱中，展示时也必须复核可见性。
        String viewer = login("moderation@example.com");
        var me = mvc.perform(get("/user/me").header("authorization", viewer)).andReturn().getResponse();
        long user = new JsonMapper().readTree(me.getContentAsByteArray()).get("data").get("id").asLong();
        db.update("INSERT INTO tb_follow(user_id,follow_user_id) VALUES(?,1)", user);
        redis.opsForZSet().add(RedisConstants.FEED_KEY + user, "23", System.currentTimeMillis());
        mvc.perform(get("/blog/of/follow").header("authorization", viewer)).andExpect(jsonPath("$.data.list[0].id").value(23));
        String platform = employee("life_platform");
        String owner = employee("admin");
        String blogs = "/admin/platform/moderation/blogs";
        String replies = "/admin/platform/moderation/comments";
        String json = "application/json";
        String hide = """
                {"blogId":23,"state":0,"hide":true,"reason":"重复推广"}
                """;
        mvc.perform(get(blogs)).andExpect(status().isUnauthorized());
        mvc.perform(put(replies + "/1").header("token", owner).contentType(json).content(hide))
                .andExpect(status().isForbidden());
        mvc.perform(get(blogs).header("token", platform)).andExpect(jsonPath("$.data.items.length()").value(10))
                .andExpect(jsonPath("$.data.hasMore").value(true));
        mvc.perform(get(replies).param("keyword", "粉藕").header("token", platform))
                .andExpect(jsonPath("$.data.items[0].blogId").value(23));
        mvc.perform(put(replies + "/1").header("token", platform).contentType(json).content(hide.replace("重复推广"," ")))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(put(replies + "/1").header("token", platform).contentType(json).content(hide))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(put(replies + "/1").header("token", platform).contentType(json).content(hide))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(get("/blog-comments/of/23")).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get(replies).param("state","2").header("token", platform))
                .andExpect(jsonPath("$.data.items[0].state").value(2));
        mvc.perform(put(blogs + "/23").header("token", platform).contentType(json).content(hide))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/blog/of/follow").header("authorization", viewer)).andExpect(jsonPath("$.data.list.length()").value(0));
        mvc.perform(put("/blog/like/23").header("authorization", viewer)).andExpect(jsonPath("$.success").value(false));
        mvc.perform(put("/blog-comments/23/item/4/like?liked=true").header("authorization", viewer))
                .andExpect(jsonPath("$.success").value(false));
        for (String path : List.of("/blog/23", "/blog/likes/23", "/blog-comments/of/23")) {
            mvc.perform(get(path)).andExpect(jsonPath("$.success").value(false));
        }
        mvc.perform(get(blogs).param("state","1").header("token", platform))
                .andExpect(jsonPath("$.data.items[0].id").value(23));
        mvc.perform(put(blogs + "/23").header("token", platform).contentType(json).content("""
                {"blogId":23,"state":1,"hide":false,"reason":"复核通过"}
                """)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/blog/23")).andExpect(jsonPath("$.data.comments").value(1));
        mvc.perform(put(replies + "/1").header("token", platform).contentType(json).content("""
                {"blogId":23,"state":2,"hide":false,"reason":"复核通过"}
                """)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/blog-comments/of/23")).andExpect(jsonPath("$.data.total").value(4));
        mvc.perform(get(replies + "/1/history").header("token", platform))
                .andExpect(jsonPath("$.data.length()").value(2)).andExpect(jsonPath("$.data[0].reason").value("复核通过"))
                .andExpect(jsonPath("$.data[0].reviewerId").value(takeout.queryForObject(
                        "SELECT id FROM life_employee WHERE username='life_platform'", Integer.class)));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM review_moderation_log", Integer.class)).isEqualTo(4);
        // 已举报可通过，作者已删除不可被平台恢复。
        db.update("UPDATE tb_blog_comments SET status=1 WHERE id=4");
        mvc.perform(put(replies + "/4").header("token", platform).contentType(json).content("""
                {"blogId":23,"state":1,"hide":false,"reason":"举报不成立"}
                """)).andExpect(jsonPath("$.code").value(1));
        db.update("UPDATE tb_blog_comments SET status=3 WHERE id=4");
        mvc.perform(put(replies + "/4").header("token", platform).contentType(json).content("""
                {"blogId":23,"state":3,"hide":false,"reason":"已删除"}
                """)).andExpect(jsonPath("$.code").value(0));
        assertThat(db.queryForObject("SELECT status+0 FROM tb_blog_comments WHERE id=4", Integer.class)).isEqualTo(3);
        db.update("UPDATE tb_blog_comments SET status=0 WHERE id=4");
    }

    /**
     * 在隔离库模拟被举报评论，验证平台权限、脱敏、分页和状态筛选。
     * @param source 点评测试数据源
     * @throws Exception 模拟请求失败
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 9)
    void reviewUsers(@Autowired @Qualifier("dataSource") javax.sql.DataSource source) throws Exception {
        String platform = employee("life_platform");
        String path = "/admin/platform/review-users";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("token", employee("admin"))).andExpect(status().isForbidden());
        mvc.perform(get(path).header("token", platform).param("page", "0")).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get(path).header("token", platform).param("keyword", "x".repeat(65)))
                .andExpect(jsonPath("$.code").value(0));
        var db = new JdbcTemplate(source);
        // 独立准备跨页数据，避免依赖其他测试注册的用户数量。
        for (int i = 0; i < 11; i++) {
            db.update("INSERT INTO tb_user(email,nick_name) VALUES(?,?)", "p35-" + i + "@example.com", "分页样例" + i);
        }
        mvc.perform(get(path).header("token", platform).param("keyword", "分页样例"))
                .andExpect(jsonPath("$.data.items.length()").value(10))
                .andExpect(jsonPath("$.data.hasMore").value(true));
        mvc.perform(get(path).header("token", platform).param("keyword", "分页样例").param("page", "2"))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].nickname").value("分页样例0"))
                .andExpect(jsonPath("$.data.hasMore").value(false));
        db.update("UPDATE tb_blog_comments SET status=1 WHERE id=4");
        try {
            var result = mvc.perform(get(path).header("token", platform).param("keyword", " 可爱多 ")
                            .param("reportedOnly", "true"))
                    .andExpect(jsonPath("$.data.items[0].id").value(5))
                    .andExpect(jsonPath("$.data.items[0].reported").value(1))
                    .andExpect(jsonPath("$.data.items[0].maskedEmail").value("u***@example.com"))
                    .andExpect(jsonPath("$.data.items[0].password").doesNotExist())
                    .andReturn().getResponse();
            assertThat(result.getHeader("Cache-Control")).contains("no-store");
            assertThat(result.getContentAsString()).doesNotContain("user5@example.com");
        } finally {
            db.update("UPDATE tb_blog_comments SET status=0 WHERE id=4");
        }
        mvc.perform(get(path).header("token", platform).param("keyword", "5").param("reportedOnly", "true"))
                .andExpect(jsonPath("$.data.items.length()").value(0));
    }

    /**
     * 模拟两人举报同一评论，验证越权、重复、驳回和隐藏的事务结果。
     * @param source 隔离点评库
     * @throws Exception 模拟请求失败
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 7)
    void reviewReports(@Autowired @Qualifier("dataSource") javax.sql.DataSource source) throws Exception {
        var db = new JdbcTemplate(source);
        String reporter = login("reporter@example.com");
        String other = login("other-reporter@example.com");
        String platform = employee("life_platform");
        String owner = employee("admin");
        String path = "/admin/platform/review-reports";
        String note = "/reports/24";
        String reply = note + "/comments/5";
        String json = "application/json";
        String reason = "{\"reason\":\"重复发布\"}";
        String hide = "{\"hide\":true,\"reason\":\"确认违规\"}";
        String dismiss = "{\"hide\":false,\"reason\":\"核查后未发现违规\"}";
        mvc.perform(post(note).contentType(json).content(reason)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("token", owner)).andExpect(status().isForbidden());
        mvc.perform(post(note).header("authorization", login("user2@example.com")).contentType(json).content(reason))
                .andExpect(jsonPath("$.success").value(false));
        mvc.perform(post(note + "/comments/1").header("authorization", reporter).contentType(json).content(reason))
                .andExpect(jsonPath("$.success").value(false));
        mvc.perform(post(note).header("authorization", reporter).contentType(json).content(reason))
                .andExpect(jsonPath("$.success").value(true));
        mvc.perform(post(note).header("authorization", reporter).contentType(json).content(reason))
                .andExpect(jsonPath("$.success").value(false));
        mvc.perform(get(path).header("token", platform).param("author", "2"))
                .andExpect(jsonPath("$.data.items[0].images").value("/tianjin.svg"));
        long noteId = db.queryForObject("SELECT id FROM review_report WHERE kind='blogs' AND target_id=24", Long.class);
        mvc.perform(put(path + "/" + noteId).header("token", owner).contentType(json).content(hide))
                .andExpect(status().isForbidden());
        mvc.perform(put(path + "/" + noteId).header("token", platform).contentType(json).content(dismiss))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(put(path + "/" + noteId).header("token", platform).contentType(json).content(hide))
                .andExpect(jsonPath("$.code").value(0));
        assertThat(db.queryForObject("SELECT hidden+0 FROM tb_blog WHERE id=24", Integer.class)).isZero();
        for (String token : java.util.List.of(reporter, other)) {
            mvc.perform(post(reply).header("authorization", token).contentType(json).content(reason))
                    .andExpect(jsonPath("$.success").value(true));
        }
        mvc.perform(get(path).header("token", platform).param("author", "4"))
                .andExpect(jsonPath("$.data.items.length()").value(2));
        mvc.perform(get("/admin/platform/review-users").header("token", platform).param("reportedOnly", "true"))
                .andExpect(jsonPath("$.data.items[0].pending").value(2));
        assertThat(db.queryForObject("SELECT status+0 FROM tb_blog_comments WHERE id=5", Integer.class)).isZero();
        long reportId = db.queryForObject("SELECT MAX(id) FROM review_report WHERE kind='comments'", Long.class);
        mvc.perform(put(path + "/" + reportId).header("token", platform).contentType(json).content(hide))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(path).header("token", platform).param("state", "HIDDEN"))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].decision").value("确认违规"));
        assertThat(db.queryForObject("SELECT status+0 FROM tb_blog_comments WHERE id=5", Integer.class)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT comments FROM tb_blog WHERE id=24", Integer.class)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM review_moderation_log WHERE kind='comments' AND target_id=5",
                Integer.class)).isEqualTo(1);
        // 普通笔记审核也应关闭相同目标的举报，不覆盖已驳回的记录。
        mvc.perform(post(note).header("authorization", other).contentType(json).content(reason))
                .andExpect(jsonPath("$.success").value(true));
        mvc.perform(put("/admin/platform/moderation/blogs/24").header("token", platform).contentType(json).content("""
                {"blogId":24,"state":0,"hide":true,"reason":"确认违规"}
                """)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(path).header("token", platform).param("state", "HIDDEN").param("author", "2"))
                .andExpect(jsonPath("$.data.items.length()").value(1));
        mvc.perform(get(path).header("token", platform).param("state", "DISMISSED").param("author", "2"))
                .andExpect(jsonPath("$.data.items.length()").value(1));
        mvc.perform(post(reply).header("authorization", login("late@example.com")).contentType(json).content(reason))
                .andExpect(jsonPath("$.success").value(false));
    }

    /**
     * 模拟双设备封禁、解封和改密，核对旧会话失效与密码登录限流。
     * @param source 隔离点评库
     * @throws Exception 模拟请求失败
     */
    @Test
    void reviewBan(@Autowired @Qualifier("dataSource") javax.sql.DataSource source) throws Exception {
        String email = "ban-test@example.com";
        String first = login(email);
        String second = login(email);
        String platform = employee("life_platform");
        long id = new JdbcTemplate(source).queryForObject("SELECT id FROM tb_user WHERE email=?", Long.class, email);
        String path = "/admin/platform/review-users/" + id;
        String json = "application/json";
        String revisionKey = "login:user:rev:" + id;
        mvc.perform(get("/user/me").header("authorization", first)).andExpect(status().isOk());
        assertThat(redis.opsForValue().get(revisionKey)).isEqualTo("0");
        assertThat(redis.getExpire(revisionKey)).isBetween(1L, 30L);
        // 每次变更都先用点餐凭据发请求，避免依赖点评接口预先刷新版本缓存。
        String cart = "/user/shoppingCart/list";
        Entry original = enter(first, true);
        mvc.perform(get(cart).header("authentication", original.header).cookie(original.cookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(1));
        String ban = "{\"banned\":true,\"revision\":0,\"reason\":\"持续刷屏\"}";
        String release = "{\"banned\":false,\"revision\":1,\"reason\":\"申诉通过\"}";
        mvc.perform(put(path).header("token", employee("admin")).contentType(json).content(ban))
                .andExpect(status().isForbidden());
        mvc.perform(put(path).header("token", platform).contentType(json).content(ban.replace("持续刷屏", " ")))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(put(path).header("token", platform).contentType(json).content(ban))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/admin/platform/review-users").header("token", platform).param("banned", "true"))
                .andExpect(jsonPath("$.data.items[0].id").value(id))
                .andExpect(jsonPath("$.data.items[0].revision").value(1));
        assertThat(redis.hasKey(revisionKey)).isFalse();
        assertThat(redis.hasKey("login:token:" + first)).isTrue();
        mvc.perform(get(cart).header("authentication", original.header).cookie(original.cookie))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/user/me").header("authorization", first)).andExpect(status().isUnauthorized());
        assertThat(redis.opsForValue().get(revisionKey)).isEqualTo("BANNED");
        redis.opsForValue().set(RedisConstants.EMAIL_CODE_KEY + emailHmac.digest(email), "123456",
                RedisConstants.EMAIL_CODE_TTL);
        mvc.perform(post("/user/login").contentType(json).content("{\"email\":\"" + email + "\",\"code\":\"123456\"}"))
                .andExpect(jsonPath("$.success").value(false)).andExpect(jsonPath("$.errorMsg").value("该账号已被限制登录点评"));
        mvc.perform(put(path).header("token", platform).contentType(json).content(release))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(put(path).header("token", platform).contentType(json).content(ban))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(get(path + "/history").header("token", platform))
                .andExpect(jsonPath("$.data.length()").value(2)).andExpect(jsonPath("$.data[0].reason").value("申诉通过"));
        // 解封不能复活旧点餐会话，重新登录后才可进入。
        mvc.perform(get(cart).header("authentication", original.header).cookie(original.cookie))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/user/me").header("authorization", second)).andExpect(status().isUnauthorized());
        String current = login(email);
        Entry renewed = enter(current, true);
        mvc.perform(get(cart).header("authentication", renewed.header).cookie(renewed.cookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/user/me").header("authorization", current)).andExpect(jsonPath("$.data.id").value(id));

        // 仅在测试 Redis 放入验证码，改密、令牌恢复、密码登录和限流均走实际服务。
        String digest = emailHmac.digest(email);
        redis.opsForValue().set(RedisConstants.EMAIL_CODE_KEY + digest, "123456", RedisConstants.EMAIL_CODE_TTL);
        String password = "Test!" + java.util.UUID.randomUUID();
        var mapper = new JsonMapper();
        mvc.perform(post("/user/password").contentType(json).content(mapper.writeValueAsString(
                        java.util.Map.of("email", email, "code", "123456", "password", password))))
                .andExpect(jsonPath("$.success").value(true));
        assertThat(new JdbcTemplate(source).queryForObject("SELECT review_revision FROM tb_user WHERE id=?",
                Long.class, id)).isEqualTo(3L);
        assertThat(redis.hasKey(revisionKey)).isFalse();
        assertThat(redis.hasKey("login:token:" + current)).isTrue();
        mvc.perform(get(cart).header("authentication", renewed.header).cookie(renewed.cookie))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/user/me").header("authorization", current)).andExpect(status().isUnauthorized());
        assertThat(redis.opsForValue().get(revisionKey)).isEqualTo("3");
        String credentials = mapper.writeValueAsString(java.util.Map.of("email", email, "password", password));
        mvc.perform(post("/user/login").contentType(json).content(credentials))
                .andExpect(jsonPath("$.success").value(true));
        String account = "login:pwd:account-limit:" + digest;
        assertThat(redis.opsForValue().get(account)).isEqualTo("1");
        assertThat(redis.getExpire(account)).isBetween(1L, 60L);
        assertThat(redis.getExpire("login:pwd:ip-limit:127.0.0.1")).isBetween(1L, 60L);
        redis.opsForValue().increment(account, 7);
        mvc.perform(post("/user/login").contentType(json).content(credentials))
                .andExpect(status().isOk()).andExpect(jsonPath("$.errorMsg").value("操作过于频繁，请稍后再试"));
    }

    /**
     * 在隔离库发布两种到店券，验证平台权限、公开展示、秒杀边界和核销明细。
     * @param source 点评测试数据源
     * @throws Exception 模拟请求失败
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 10)
    void reviewVouchers(@Autowired @Qualifier("dataSource") javax.sql.DataSource source) throws Exception {
        var db = new JdbcTemplate(source);
        String platform = employee("life_platform");
        String owner = employee("admin");
        String path = "/admin/platform/review-vouchers";
        String json = "application/json";
        String ordinary = """
                {"shopId":2,"title":"P36到店券","rules":"限堂食","type":0,"payValue":880,"actualValue":1000}
                """;
        mvc.perform(get(path).param("type", "0")).andExpect(status().isUnauthorized());
        mvc.perform(post(path).header("token", owner).contentType(json).content(ordinary))
                .andExpect(status().isForbidden());
        mvc.perform(get(path).header("token", platform).param("type", "9")).andExpect(jsonPath("$.code").value(0));
        mvc.perform(post(path).header("token", platform).contentType(json).content(ordinary.replace("880", "1001")))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(post(path).header("token", platform).contentType(json).content(ordinary.replace(":2,", ":999999,")))
                .andExpect(jsonPath("$.code").value(0));
        var result = mvc.perform(post(path).header("token", platform).contentType(json).content(ordinary))
                .andExpect(jsonPath("$.code").value(1)).andReturn();
        long id = new JsonMapper().readTree(result.getResponse().getContentAsByteArray()).get("data").asLong();
        mvc.perform(get(path).header("token", platform).param("type", "0").param("keyword", " P36 "))
                .andExpect(jsonPath("$.data.items[0].id").value(id))
                .andExpect(jsonPath("$.data.items[0].payValue").value(880));
        mvc.perform(get("/voucher/list/2")).andExpect(jsonPath("$.data[0].id").value(id));
        mvc.perform(put(path + "/" + id).header("token", platform).param("listed", "false"))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/voucher/list/2")).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(put(path + "/" + id).header("token", platform).param("listed", "false"))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(put(path + "/" + id).header("token", platform).param("listed", "true"))
                .andExpect(jsonPath("$.code").value(1));
        String sale = """
                {"shopId":2,"title":"P36秒杀","rules":"一人一张","type":1,"payValue":500,"actualValue":1000,
                 "stock":12,"beginTime":"2037-01-01 10:00","endTime":"2037-01-01 11:00"}
                """;
        for (String invalid : java.util.List.of(sale.replace("11:00", "10:00"), sale.replace(":12,", ":0,"),
                sale.replace("2037", "2020"))) {
            mvc.perform(post(path).header("token", platform).contentType(json).content(invalid))
                    .andExpect(jsonPath("$.code").value(0));
        }
        var published = mvc.perform(post(path).header("token", platform).contentType(json).content(sale))
                .andExpect(jsonPath("$.code").value(1)).andReturn();
        long flash = new JsonMapper().readTree(published.getResponse().getContentAsByteArray()).get("data").asLong();
        mvc.perform(put(path + "/" + flash).header("token", platform).param("listed", "false"))
                .andExpect(jsonPath("$.code").value(0));
        // 模拟超过前端安全整数范围的已核销记录，保留完整订单号。
        db.update("INSERT INTO tb_voucher_order(id,user_id,voucher_id,status,use_time) VALUES(9007199254740993,1,?,3,NOW())", flash);
        mvc.perform(get(path).header("token", platform).param("type", "1").param("keyword", "P36"))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].stock").value(12))
                .andExpect(jsonPath("$.data.items[0].beginTime").value("2037-01-01 10:00:00"))
                .andExpect(jsonPath("$.data.items[0].usedCount").value(1));
        String records = path + "/" + flash + "/records";
        mvc.perform(get(records).header("token", owner)).andExpect(status().isForbidden());
        mvc.perform(get(records).header("token", platform))
                .andExpect(jsonPath("$.data.items[0].id").value("9007199254740993"))
                .andExpect(jsonPath("$.data.items[0].status").value(3))
                .andExpect(jsonPath("$.data.items[0].usedAt").exists());
    }

    /**
     * 真实双库核验店长、员工和平台权限，完整走通下单、支付、预览、核销与审计。
     * @param source 临时点评库
     * @throws Exception 登录或请求失败
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 9)
    void voucherTrade(@Autowired @Qualifier("dataSource") javax.sql.DataSource source) throws Exception {
        var db = new JdbcTemplate(source);
        db.update("INSERT INTO tb_voucher(id,shop_id,title,pay_value,actual_value) VALUES(37001,25,'到店测试',800,1000)");
        String customer = login("trade37@example.com");
        String owner = employee("admin");
        String other = employee("shop2");
        String platform = employee("life_platform");
        String merchant = "/admin/voucher-orders";
        String audit = "/admin/platform/voucher-orders";
        String json = "application/json";
        mvc.perform(get(merchant).header("token",platform)).andExpect(status().isForbidden());
        mvc.perform(get(audit).header("token",owner)).andExpect(status().isForbidden());
        String staff = employee("test_staff");
        mvc.perform(get(merchant).header("token",staff)).andExpect(status().isForbidden());
        Long employeeId = takeout.queryForObject("SELECT id FROM life_employee WHERE username='test_staff'", Long.class);
        // 复用旧会话，验证专属授权和撤销在下一次访问立即生效。
        String grant = "/admin/employee/" + employeeId + "/permissions";
        mvc.perform(put(grant).header("token",owner).contentType(json).content("{\"permissions\":[\"VOUCHER_VERIFY\"]}"))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(merchant).header("token",staff)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(put(grant).header("token",owner).contentType(json).content("{\"permissions\":[]}"))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(merchant).header("token",staff)).andExpect(status().isForbidden());
        mvc.perform(post("/voucher-order/buy/37001")).andExpect(status().isUnauthorized());
        var buy = mvc.perform(post("/voucher-order/buy/37001").header("authorization",customer))
                .andExpect(jsonPath("$.success").value(true)).andReturn();
        String id = new JsonMapper().readTree(buy.getResponse().getContentAsByteArray()).get("data").asString();
        String path = "/voucher-order/" + id;
        mvc.perform(post(path + "/pay").header("authorization",customer)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get("/voucher-order/mine?state=2").header("authorization",customer))
                .andExpect(jsonPath("$.data[0].id").value(id));
        var response = mvc.perform(post(path + "/code").header("authorization",customer))
                .andExpect(jsonPath("$.success").value(true)).andReturn();
        String code = new JsonMapper().readTree(response.getResponse().getContentAsByteArray()).get("data").get("code").asString();
        String preview = "{\"code\":\"" + code + "\"}";
        String body = "{\"code\":\"" + code + "\",\"id\":\"" + id + "\"}";
        mvc.perform(post(merchant + "/preview").header("token",other).contentType(json).content(preview))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(get(merchant + "/" + id).header("token",other)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(post(merchant + "/preview").header("token",owner).contentType(json).content(preview))
                .andExpect(jsonPath("$.data.id").value(id));
        mvc.perform(post(merchant + "/verify").header("token",owner).contentType(json).content(body))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(merchant + "/records").header("token",owner)).andExpect(jsonPath("$.data.items[0].id").value(id));
        mvc.perform(get(audit + "/" + id + "/logs").header("token",platform))
                .andExpect(jsonPath("$.data[2].action").value("VERIFY"));
        // 隔离库本次支付八元，券面十元及旧记录均不能进入实付金额。
        mvc.perform(get("/admin/platform/analytics/vouchers?range=LAST_30_DAYS").header("token", platform))
                .andExpect(jsonPath("$.data.metrics.paidFen").value(800))
                .andExpect(jsonPath("$.data.metrics.verifiedFen").value(800))
                .andExpect(jsonPath("$.data.verifyRate").value(100.0));
        mvc.perform(get(audit + "/compensations").header("token",platform)).andExpect(jsonPath("$.code").value(1));
        mvc.perform(get(audit + "/refunds").header("token",platform)).andExpect(jsonPath("$.code").value(1));
        // 仅在一次性隔离库将这笔已完成交易移至历史日期，验证午夜边界和跨日转化。
        db.update("UPDATE tb_voucher_order SET create_time='2020-02-28 23:50:00',pay_time='2020-02-28 23:59:59',"
                + "use_time='2020-02-29 00:00:00' WHERE id=?", id);
        db.update("UPDATE tb_voucher_order_log SET create_time=IF(action='VERIFY','2020-02-29 00:00:00',"
                + "'2020-02-28 23:59:59') WHERE order_id=?", id);
        String custom = "/admin/platform/analytics/vouchers?range=CUSTOM&startDate=2020-02-";
        mvc.perform(get(custom + "28&endDate=2020-02-28").header("token", platform))
                .andExpect(jsonPath("$.data.metrics.paidFen").value(800))
                .andExpect(jsonPath("$.data.metrics.verified").value(0))
                .andExpect(jsonPath("$.data.verifyRate").value(100.0));
        mvc.perform(get(custom + "29&endDate=2020-02-29").header("token", platform))
                .andExpect(jsonPath("$.data.metrics.paidFen").value(0))
                .andExpect(jsonPath("$.data.previous.paidFen").value(800))
                .andExpect(jsonPath("$.data.previous.verified").value(0))
                .andExpect(jsonPath("$.data.trend['00:00'].verifiedFen").value(800));
        // 模拟中午查看报表，昨天深夜支付不应进入同期，本日零点的核销仍需入账。
        var noon = java.time.LocalDateTime.of(2020, 2, 29, 12, 0);
        var today = com.ease2k.life.server.analytics.AnalyticsRange.resolve("TODAY", null, null, noon);
        var partial = analyticsService.report("vouchers", today);
        assertThat(((java.util.Map<?, ?>) partial.get("previous")).get("paidFen")).isEqualTo(0L);
        assertThat(((java.util.Map<?, ?>) partial.get("metrics")).get("verifiedFen")).isEqualTo(800L);

        // 同一买家既付券又重复下单，独立访客单列。外卖样本回滚，避免影响后续对账。
        var buyer = db.queryForObject("SELECT user_id FROM tb_voucher_order WHERE id=?", Long.class, id);
        MerchantScope.within(25, () -> new TransactionTemplate(takeoutManager).execute(tx -> {
            tx.setRollbackOnly();
            takeout.update("INSERT IGNORE INTO user(openid) VALUES(?),('p383-guest'),('life:3830001')", "life:" + buyer);
            takeout.update("""
                    INSERT INTO orders(number,status,user_id,address_book_id,order_time,amount,pay_status)
                    SELECT CONCAT('p383-',u.id,'-',d.n),5,u.id,1,'2020-02-28 10:00:00',10,1
                    FROM user u CROSS JOIN (SELECT 1 n UNION ALL SELECT 2) d
                    WHERE u.openid IN (?,'p383-guest','life:3830001')
                    """, "life:" + buyer);
            // 空串、非法和越界值均为访客，缺少用户行时 LEFT JOIN 产生 NULL。
            takeout.update("INSERT INTO user(openid) VALUES (''),('life:x'),('life:9223372036854775808'),"
                    + "('life:9223372036854775807'),('life:0003830001')");
            takeout.update("""
                    INSERT INTO orders(number,status,user_id,address_book_id,order_time,amount,pay_status)
                    SELECT CONCAT('edge-',id),5,id,1,'2020-02-28 10:00:00',10,1 FROM user
                    WHERE openid IN ('','life:x','life:9223372036854775808','life:9223372036854775807','life:0003830001')
                    UNION ALL SELECT 'edge-null',5,999999999,1,'2020-02-28 10:00:00',10,1
                    """);
            var yesterday = com.ease2k.life.server.analytics.AnalyticsRange.resolve("YESTERDAY", null, null, noon);
            var users = analyticsService.report("users", yesterday);
            var metrics = (java.util.Map<?, ?>) users.get("metrics");
            assertThat(metrics.get("buyers")).isEqualTo(4L);
            assertThat(metrics.get("guests")).isEqualTo(5L);
            var prior = (java.util.Map<?, ?>) analyticsService.report("users", today).get("previous");
            assertThat(prior.get("buyers")).isEqualTo(4L);
            assertThat(prior.get("guests")).isEqualTo(5L);
            return true;
        }));
    }

    /**
     * 使用真实双库和管理员拦截器核对统计路由、日期补零与角色隔离。
     * @throws Exception 请求失败
     */
    @Test
    void analytics() throws Exception {
        String path = "/admin/platform/analytics/";
        String platform = employee("life_platform");
        mvc.perform(get(path + "overview")).andExpect(status().isUnauthorized());
        mvc.perform(get(path + "overview").header("token", employee("admin"))).andExpect(status().isForbidden());
        String security = "UPDATE life_account_security SET must_change=? WHERE employee_id="
                + "(SELECT id FROM life_employee WHERE username='life_platform')";
        takeout.update(security, true);
        try {
            mvc.perform(get(path + "overview").header("token", platform)).andExpect(status().isForbidden());
        } finally {
            takeout.update(security, false);
        }
        mvc.perform(get(path + "overview?range=CUSTOM").header("token", platform)).andExpect(jsonPath("$.code").value(0));
        mvc.perform(get(path + "todos").header("token", platform)).andExpect(jsonPath("$.data.reports").isNumber());
        // 已命中缓存也必须重新鉴权，非法筛选不能访问其他统计键。
        mvc.perform(get(path + "todos").header("token", employee("admin"))).andExpect(status().isForbidden());
        assertThat(redis.getExpire("life:analytics:v1:todos")).isBetween(1L, 15L);
        mvc.perform(get(path + "rankings?kind=unknown").header("token", platform)).andExpect(jsonPath("$.code").value(0));
        for (String kind : List.of("completed", "netFen", "verified", "score", "reviews", "liked", "discussed", "shopPosts", "shopComments")) {
            mvc.perform(get(path + "rankings?kind=" + kind).header("token", platform))
                    .andExpect(jsonPath("$.data.items").isArray());
        }
        for (String section : List.of("overview", "users", "merchants", "takeout", "vouchers", "content")) {
            mvc.perform(get(path + section + "?range=YESTERDAY").header("token", platform))
                    .andExpect(jsonPath("$.data.trend.length()").value(24));
            mvc.perform(get(path + section).header("token", platform))
                    .andExpect(jsonPath("$.data.trend.length()").value(7));
        }
    }

    /**
     * 对实际映射的 SQL 做执行计划检查。小样本只记录本地延迟，不断言生产容量。
     * @param review 点评会话
     * @param takeoutSessions 外卖会话
     * @throws Exception 请求或查询失败
     */
    @Test
    @org.junit.jupiter.api.Order(Integer.MAX_VALUE - 2)
    void analyticsPlans(@Autowired @Qualifier("reviewSessions") SqlSessionFactory review,
                        @Autowired @Qualifier("takeoutSessions") SqlSessionFactory takeoutSessions) throws Exception {
        var now = java.time.LocalDateTime.now(com.ease2k.life.server.analytics.AnalyticsRange.ZONE);
        var window = com.ease2k.life.server.analytics.AnalyticsRange.resolve("LAST_30_DAYS", null, null, now);
        if (Boolean.getBoolean("life.test.analytics-cache")) {
            AnalyticsLoad.cache(analyticsService, redis, now);
        }
        if (Boolean.getBoolean("life.test.analytics-reports")) {
            AnalyticsLoad.reports(analyticsService, now);
        }
        if (Boolean.getBoolean("life.test.analytics-load")) {
            AnalyticsLoad.run(review, takeoutSessions, window);
        }
        for (String name : List.of("mapper.OrderAnalyticsMapper.orders", "review.mapper.CommunityAnalyticsMapper.overview",
                "review.mapper.CommunityAnalyticsMapper.trades")) {
            var cfg = (name.startsWith("review") ? review : takeoutSessions).getConfiguration();
            var statement = cfg.getMappedStatement("com.ease2k.life.server." + name);
            var params = java.util.Map.of("r", window);
            var bound = statement.getBoundSql(params);
            try (var connection = cfg.getEnvironment().getDataSource().getConnection();
                 var sql = connection.prepareStatement("EXPLAIN FORMAT=TRADITIONAL " + bound.getSql())) {
                cfg.newParameterHandler(statement, params, bound).setParameters(sql);
                try (var rows = sql.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    do {
                        System.out.printf("P38 %s %s %s %s%n", name, rows.getString("table"),
                                rows.getString("type"), rows.getString("key"));
                    } while (rows.next());
                }
            }
        }
        String platform = employee("life_platform");
        for (int days : List.of(7, 30)) {
            String key = "life:analytics:v1:overview:" + window.end().minusDays(days - 1) + ":" + window.end();
            String url = "/admin/platform/analytics/overview?range=LAST_" + days + "_DAYS";
            long[] cold = new long[20], warm = new long[20];
            for (int i = 0; i < cold.length; i++) {
                redis.delete(key);
                for (var timings : List.of(cold, warm)) {
                    long start = System.nanoTime();
                    mvc.perform(get(url).header("token", platform)).andExpect(jsonPath("$.data.trend.length()").value(days));
                    timings[i] = System.nanoTime() - start;
                    assertThat(redis.hasKey(key)).isTrue();
                }
            }
            java.util.Arrays.sort(cold);
            java.util.Arrays.sort(warm);
            System.out.printf("P38 %dd MockMvc P95 cold=%.2fms warm=%.2fms%n", days, cold[18] / 1e6, warm[18] / 1e6);
        }
    }

    /**
     * 在隔离 Redis 模拟旧持有者失去租约、失败释放与缓存命中。
     */
    @Test
    void analyticsLease() {
        var first = new com.ease2k.life.server.analytics.AnalyticsCacheService(redis);
        var next = new com.ease2k.life.server.analytics.AnalyticsCacheService(redis);
        String key = "life:analytics:v1:lease-test";
        assertThatThrownBy(() -> first.get("lease-test", null, () -> {
            throw new IllegalStateException("模拟回源失败");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(redis.hasKey(key)).isFalse();
        var slow = first.get("lease-test", null, () -> {
            // 强制本次测试键过期，后继先完成，旧持有者只能向本次请求返回自己的结果。
            redis.delete(key);
            next.get("lease-test", null, () -> java.util.Map.of("count", 2));
            return java.util.Map.of("count", 1);
        });
        assertThat(slow).containsEntry("count", 1);
        assertThat(next.get("lease-test", null, () -> {
            throw new AssertionError("不应再次回源");
        })).containsEntry("count", 2);
    }

    /**
     * 在一次性 Redis 真实触发 WRONGTYPE，保留异类键。仅损坏的字符串允许安全重建。
     */
    @Test
    void analyticsRecovery() {
        var cache = new com.ease2k.life.server.analytics.AnalyticsCacheService(redis);
        String name = "recovery";
        String key = "life:analytics:v1:" + name;
        redis.opsForHash().put(key, "other", "keep");
        assertThat(cache.get(name, null, () -> java.util.Map.of("count", 1))).containsEntry("count", 1);
        assertThat(redis.opsForHash().get(key, "other")).isEqualTo("keep");
        redis.delete(key);
        for (String raw : List.of("null", "{", "[]", "{}")) {
            redis.opsForValue().set(key, raw);
            assertThat(cache.get(name, null, () -> java.util.Map.of("count", 2))).containsEntry("count", 2);
            assertThat(redis.getExpire(key)).isBetween(1L, 15L);
            assertThat(cache.get(name, null, java.util.Map::of)).containsEntry("count", 2);
        }
    }

    /**
     * 新旧入口并发提交跨城市的同名申请，只有一方能占用名称；驳回后旧申请仍保留。
     * @throws Exception 请求、并发等待或响应解析失败
     */
    @Test
    void shopNameReservation() throws Exception {
        String token = login("shop-name@example.com");
        String profile = """
                {"name":"Name 同名店","typeId":1,"city":"武汉","area":"洪山区","address":"测试街 1 号"}
                """;
        // 基础目录已在迁移中预占，不能通过大小写或首尾空白绕过。
        mvc.perform(post("/merchant/shops").header("authorization", token).contentType("application/json")
                        .content(profile.replace("Name 同名店", "\u00a0　江城声场 ktv ")))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("该店铺名称已使用或正在审核，请更换名称"));
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var start = new java.util.concurrent.CyclicBarrier(2);
            var tasks = List.of("/shop", "/merchant/shops").stream().map(path -> pool.submit(() -> {
                String body = path.equals("/shop") ? profile : profile.replace("Name 同名店", "　NAME 同名店 ")
                        .replace("武汉", "天津");
                start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                var result = mvc.perform(post(path).header("authorization", token)
                        .contentType("application/json").content(body)).andExpect(status().isOk()).andReturn();
                return new JsonMapper().readTree(result.getResponse().getContentAsByteArray()).get("success").asBoolean();
            })).toList();
            assertThat(List.of(tasks.get(0).get(), tasks.get(1).get())).containsExactlyInAnyOrder(true, false);
        }
        var params = java.util.Map.of("name", "Name 同名店");
        long id = review.queryForObject("SELECT id FROM tb_shop_submission WHERE name=:name AND state=2", params, Long.class);
        mvc.perform(put("/admin/platform/moderation/shops/" + id).header("token", employee("life_platform"))
                .contentType("application/json").content("""
                        {"state":2,"hide":true,"reason":"资料不全"}
                        """)).andExpect(jsonPath("$.code").value(1));
        assertThat(review.queryForList("SELECT claims FROM tb_shop_name WHERE name=:name", params, Long.class)).isEmpty();
        assertThat(review.queryForObject("SELECT state FROM tb_shop_submission WHERE id=:id",
                java.util.Map.of("id", id), Integer.class)).isEqualTo(3);
        review.update("DELETE FROM review_moderation_log WHERE kind='shops' AND target_id=:id", java.util.Map.of("id", id));
        review.update("DELETE FROM tb_shop_submission WHERE id=:id", java.util.Map.of("id", id));
    }

    /**
     * 仅填写必填资料，验证无图无定位也可审核，附近查询不会把未定位店铺当成真实坐标。
     * @param geo 附近商铺查询服务
     * @throws Exception 请求或解析失败
     */
    @Test
    void minimalShop(@Autowired com.ease2k.life.merchant.service.ShopGeoService geo) throws Exception {
        String token = login("minimal-shop@example.com");
        String body = """
                {"name":"无图店铺","typeId":1,"city":"武汉市","area":"洪山区","address":"珞喻路 1 号"}
                """;
        // 缺少一半坐标、非法图片或空地址仍应被拒绝。
        for (String invalid : List.of(body.replace("{", "{\"x\":114,"),
                body.replace("{", "{\"images\":\"http://invalid.test/a.jpg\","),
                body.replace("珞喻路 1 号", " "))) {
            mvc.perform(post("/merchant/shops").header("authorization", token).contentType("application/json")
                    .content(invalid)).andExpect(jsonPath("$.success").value(false));
        }
        var result = mvc.perform(post("/merchant/shops").header("authorization", token)
                .contentType("application/json").content(body)).andExpect(jsonPath("$.success").value(true)).andReturn();
        long application = new JsonMapper().readTree(result.getResponse().getContentAsByteArray()).get("data").get("id").asLong();
        mvc.perform(put("/admin/platform/moderation/shops/" + application).header("token", employee("life_platform"))
                .contentType("application/json").content("""
                        {"state":2,"hide":false,"reason":"核对地址通过"}
                        """)).andExpect(jsonPath("$.code").value(1));
        var params = java.util.Map.of("id", application);
        long id = review.queryForObject("SELECT shop_id FROM tb_shop_submission WHERE id=:id", params, Long.class);
        try {
            Shop shop = shops.selectById(id);
            assertThat(shop.getImages()).isEmpty();
            assertThat(shop.getCity()).isEqualTo("武汉");
            assertThat(geo.nearby(0, null, 1, 0d, 0d, 500)).extracting(Shop::getId).doesNotContain(id);
            assertThat(shops.nearby(0, null, 0d, 0d, 500, 0, 5, ShopMapper.Bounds.around(0, 0, 500))).extracting(Shop::getId).doesNotContain(id);
        } finally {
            review.update("DELETE FROM review_moderation_log WHERE kind='shops' AND target_id=:id", params);
            review.update("DELETE FROM tb_shop_submission WHERE id=:id", params);
            review.update("DELETE FROM tb_shop_owner WHERE shop_id=:id", java.util.Map.of("id", id));
            shopService.removeById(id);
        }
    }

    /**
     * 验证申请隔离、审核幂等、归属及独立的 Takeout 状态。
     * @param merchantCatalog 外卖侧读取的门店资料
     * @throws Exception 请求或响应解析失败
     */
    @Test
    void lifeMerchantOwnsShopBeforeTakeoutApplication(@Autowired com.ease2k.life.merchant.MerchantCatalogService merchantCatalog) throws Exception {
        String token = login("life-owner@example.com");
        String profile = """
                {"name":"Life 商户自建测试店","typeId":1,"images":"/wuhan.svg","city":"武汉",
                 "area":"测试商圈","address":"测试街道 1 号","x":114.3,"y":30.5,"avgPrice":20,
                 "openHours":"10:00-20:00"}
                """;
        var created = mvc.perform(post("/merchant/shops").header("authorization", token)
                        .contentType("application/json").content(profile))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.name").value("Life 商户自建测试店"))
                .andReturn();
        long application = new JsonMapper().readTree(created.getResponse().getContentAsByteArray())
                .get("data").get("id").asLong();
        mvc.perform(get("/merchant/shops").header("authorization", token))
                .andExpect(jsonPath("$.data[0].state").value(2));
        mvc.perform(get("/merchant/shops").header("authorization", login("life-outsider@example.com")))
                .andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(get("/shop/of/name").param("name", "Life 商户自建测试店"))
                .andExpect(jsonPath("$.data").isEmpty());
        String platform = employee("life_platform");
        String queue = "/admin/platform/moderation/shops";
        mvc.perform(get(queue).param("state", "2").param("keyword", "自建测试").header("token", platform))
                .andExpect(jsonPath("$.data.items[0].id").value(application));
        String approval = """
                {"state":2,"hide":false,"reason":"资料通过"}
                """;
        for (int code : List.of(1, 0)) {
            mvc.perform(put(queue + "/" + application).header("token", platform)
                    .contentType("application/json").content(approval)).andExpect(jsonPath("$.code").value(code));
        }
        var owned = mvc.perform(get("/merchant/shops").header("authorization", token))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].state").value(0)).andReturn();
        long id = new JsonMapper().readTree(owned.getResponse().getContentAsByteArray()).get("data").get(0).get("id").asLong();
        mvc.perform(get("/shop/" + id)).andExpect(jsonPath("$.data.name").value("Life 商户自建测试店"));
        // 申请转为公开店铺后仍占用原名，下方改名成功后旧入口才能再次使用它。
        mvc.perform(post("/merchant/shops").header("authorization", token).contentType("application/json")
                        .content(profile.replace("Life 商户自建测试店", " life 商户自建测试店 ")))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("该店铺名称已使用或正在审核，请更换名称"));
        assertThat(takeout.queryForList("SELECT shop_id FROM life_merchant WHERE shop_id=?", Long.class, id)).isEmpty();
        mvc.perform(get("/merchant/shops").header("authorization", token))
                .andExpect(jsonPath("$.data[0].id").value(id));
        mvc.perform(get("/merchant/shops/" + id).header("authorization", login("life-outsider@example.com")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));

        String edit = """
                {"original":{"name":"Life 商户自建测试店","typeId":1,"images":"/wuhan.svg","city":"武汉",
                  "area":"测试商圈","address":"测试街道 1 号","x":114.3,"y":30.5,"avgPrice":20,"openHours":"10:00-20:00"},
                 "value":{"name":"Life 商户自建测试店·已更新","typeId":1,"images":"/wuhan.svg","city":"武汉",
                  "area":"测试商圈","address":"测试街道 2 号","x":114.3,"y":30.5,"avgPrice":25,"openHours":"10:00-21:00"}}
                """;
        mvc.perform(put("/merchant/shops/" + id).header("authorization", token)
                        .contentType("application/json").content(edit))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get("/merchant/shops/" + id).header("authorization", token))
                .andExpect(jsonPath("$.data.name").value("Life 商户自建测试店·已更新"))
                .andExpect(jsonPath("$.data.address").value("测试街道 2 号"));
        takeout.update("INSERT INTO life_merchant(shop_id,name,address,enabled) VALUES(?,?,?,0)", id,
                "旧快照", "旧地址");
        try {
            assertThat(merchantCatalog.summary(id)).containsEntry("name", "Life 商户自建测试店·已更新");
            assertThat(merchantCatalog.delivery(id)).containsEntry("storeAddress", "测试街道 2 号");
        } finally {
            takeout.update("DELETE FROM life_merchant WHERE shop_id=?", id);
        }
        // 旧接口也必须进入队列，不能覆盖他人的公开店铺。
        String outsider = login("life-outsider@example.com");
        mvc.perform(put("/shop").header("authorization", outsider).contentType("application/json")
                .content("{\"id\":" + id + ",\"name\":\"越权变更\"}")).andExpect(jsonPath("$.success").value(false));
        var legacy = mvc.perform(post("/shop").header("authorization", outsider).contentType("application/json")
                .content(profile)).andExpect(jsonPath("$.success").value(true)).andReturn();
        long rejected = new JsonMapper().readTree(legacy.getResponse().getContentAsByteArray()).get("data").asLong();
        mvc.perform(put(queue + "/" + rejected).header("token", platform).contentType("application/json")
                .content(approval.replace("false", "true").replace("资料通过", "重复店铺")))
                .andExpect(jsonPath("$.code").value(1));
        mvc.perform(get("/merchant/shops").header("authorization", outsider))
                .andExpect(jsonPath("$.data[0].state").value(3)).andExpect(jsonPath("$.data[0].reason").value("重复店铺"));
        review.update("DELETE FROM review_moderation_log WHERE kind='shops' AND target_id IN (:ids)",
                java.util.Map.of("ids", List.of(application, rejected)));
        review.update("DELETE FROM tb_shop_submission WHERE id IN (:ids)", java.util.Map.of("ids", List.of(application, rejected)));
        // 清理自建目录，避免影响同库中其他门店查询断言。
        review.update("DELETE FROM tb_shop_owner WHERE shop_id=:shop", java.util.Map.of("shop", id));
        shopService.removeById(id);
    }

    /**
     * 独立账号可恢复申请，顾客令牌无权代办；驳回重提通过后才可编辑和申请外卖。
     * @throws Exception 请求或响应解析失败
     */
    @Test
    void independentMerchantRegistration() throws Exception {
        String base = "/merchant-api/";
        String header = "X-Merchant-Token";
        String json = "application/json";
        String account = """
                {"username":"lifeTrial","password":"Trial!Pass2026","phone":"13800000000"}
                """;
        String profile = """
                {"name":"注册试用店","typeId":1,"city":"武汉","area":"洪山区","address":"测试路 2 号"}
                """;
        var mapper = new JsonMapper();
        mvc.perform(get(base + "me").header("authorization", login("independent@example.com")))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(base + "register").contentType(json).content(account.replace("Trial!Pass2026","short")))
                .andExpect(jsonPath("$.success").value(false));
        var registered = mvc.perform(post(base + "register").contentType(json).content(account))
                .andExpect(jsonPath("$.success").value(true)).andReturn();
        String token = mapper.readTree(registered.getResponse().getContentAsByteArray()).get("data").asString();
        mvc.perform(post(base + "register").contentType(json).content(account.replace("lifeTrial","LIFETRIAL")))
                .andExpect(jsonPath("$.success").value(false));
        mvc.perform(get(base + "me").header(header, token)).andExpect(jsonPath("$.data.state").value(-1))
                .andExpect(jsonPath("$.data.password").doesNotExist());
        mvc.perform(get(base + "categories").header(header, token)).andExpect(jsonPath("$.data[0].name").exists());
        mvc.perform(post(base + "submit").header(header, token).contentType(json).content(profile))
                .andExpect(jsonPath("$.success").value(true));
        mvc.perform(post(base + "submit").header(header, token).contentType(json).content(profile.replace("试用","重复")))
                .andExpect(jsonPath("$.success").value(false));
        mvc.perform(get(base + "takeout").header(header, token)).andExpect(jsonPath("$.success").value(false));
        mvc.perform(post(base + "logout").header(header, token)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(base + "me").header(header, token)).andExpect(status().isUnauthorized());
        mvc.perform(post(base + "login").contentType(json).content(account.replace("Pass","Wrong")))
                .andExpect(jsonPath("$.success").value(false));
        var loginResult = mvc.perform(post(base + "login").contentType(json).content(account))
                .andExpect(jsonPath("$.success").value(true)).andReturn();
        token = mapper.readTree(loginResult.getResponse().getContentAsByteArray()).get("data").asString();
        String platform = employee("life_platform");
        String queue = "/admin/platform/moderation/shops";
        for (boolean reject : List.of(true, false)) {
            mvc.perform(get(base + "me").header(header, token)).andExpect(jsonPath("$.data.state").value(2));
            var pending = mvc.perform(get(queue).header("token", platform).param("state", "2").param("keyword", "注册试用店"))
                    .andExpect(jsonPath("$.data.items[0].merchantUsername").value("lifeTrial")).andReturn();
            long id = mapper.readTree(pending.getResponse().getContentAsByteArray()).get("data").get("items").get(0).get("id").asLong();
            mvc.perform(put(queue + "/" + id).header("token", platform).contentType(json).content("""
                    {"state":2,"hide":%s,"reason":"已核验"}
                    """.formatted(reject))).andExpect(jsonPath("$.code").value(1));
            if (reject) {
                mvc.perform(get(base + "me").header(header, token)).andExpect(jsonPath("$.data.state").value(3))
                        .andExpect(jsonPath("$.data.reason").value("已核验"));
                mvc.perform(post(base + "submit").header(header, token).contentType(json).content(profile))
                        .andExpect(jsonPath("$.success").value(true));
            }
        }
        var approved = mvc.perform(get(base + "me").header(header, token))
                .andExpect(jsonPath("$.data.state").value(0)).andReturn();
        var data = mapper.readTree(approved.getResponse().getContentAsByteArray()).get("data");
        String original = data.get("profile").toString();
        String edit = "{\"original\":" + original + ",\"value\":" + original.replace("试用","更新") + "}";
        mvc.perform(put(base + "profile").header(header, token).contentType(json).content(edit))
                .andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(base + "me").header(header, token)).andExpect(jsonPath("$.data.profile.name").value("注册更新店"));
        mvc.perform(get(base + "takeout").header(header, token)).andExpect(jsonPath("$.data.registered").value(false));
        mvc.perform(post(base + "takeout").header(header, token).contentType(json).content("""
                {"contact":"测试","phone":"13800000000","statement":"经营人"}
                """)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(base + "takeout").header(header, token)).andExpect(jsonPath("$.data.records[0].state").value("PENDING"));
        // 仅本店认证商家可申请，审批后不返回第二套密码。
        long shopId = data.get("shopId").asLong();
        mvc.perform(post(base + "enter").header(header, token)).andExpect(jsonPath("$.success").value(false));
        mvc.perform(post("/merchant-applications/" + shopId).header("authorization", login("independent@example.com"))
                .contentType(json).content("""
                {"contact":"测试","phone":"13800000000","statement":"经营人"}
                """)).andExpect(jsonPath("$.success").value(false));
        String applications = "/admin/platform/applications";
        String shopsApi = "/admin/platform/shops";
        mvc.perform(get(shopsApi).param("keyword", "注册更新店").header("token", platform))
                .andExpect(jsonPath("$.data.records[0].merchantUsername").value("lifeTrial"));
        var pending = mvc.perform(get(applications).header("token", platform))
                .andExpect(jsonPath("$.data.records[0].merchantUsername").value("lifeTrial"))
                .andExpect(jsonPath("$.data.records[0].applicantIsMerchant").value(true)).andReturn();
        long application = mapper.readTree(pending.getResponse().getContentAsByteArray()).get("data")
                .get("records").get(0).get("id").asLong();
        mvc.perform(post(applications + "/" + application + "/decision").header("token", platform)
                .contentType(json).content("""
                {"decision":"APPROVE","note":"核实通过"}
                """)).andExpect(jsonPath("$.code").value(1)).andExpect(jsonPath("$.data.initialPassword").doesNotExist());
        mvc.perform(get(base + "takeout").header(header, token)).andExpect(jsonPath("$.data.linked").value(true));
        var access = mvc.perform(post(base + "enter").header(header, token))
                .andExpect(jsonPath("$.data.userName").value("lifeTrial")).andReturn();
        var session = mapper.readTree(access.getResponse().getContentAsByteArray()).get("data");
        String business = session.get("token").asString();
        long employeeId = session.get("id").asLong();
        // 新库允许空值，仍须兼容旧员工表的非空字段，且不能复制商家的手机号。
        assertThat(takeout.queryForObject("""
                SELECT COUNT(*) FROM life_employee WHERE id=? AND phone='00000000000'
                    AND sex='0' AND id_number='000000000000000000'
                """, Integer.class, employeeId)).isEqualTo(1);
        // 即便有人知道内部岗位名，也不允许经旧密码入口登录。
        String principal = takeout.queryForObject("SELECT username FROM life_employee WHERE id=?", String.class, employeeId);
        mvc.perform(post("/admin/employee/login").contentType(json)
                .content(mapper.writeValueAsString(java.util.Map.of("username", principal, "password", "Trial!Pass2026"))))
                .andExpect(jsonPath("$.code").value(0));
        // 普通员工不得抢占其他独立商家将来的岗位名。
        mvc.perform(post("/admin/employee").header("token", business).contentType(json)
                .content("{\"username\":\"@LIFE:999999\",\"name\":\"测试员工\"}"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value("该账号前缀由商家中心保留，请更换员工账号"));
        String owners = shopsApi + "/" + shopId + "/owners";
        mvc.perform(get(owners).header("token", platform)).andExpect(jsonPath("$.data[0].linked").value(true))
                .andExpect(jsonPath("$.data[0].username").value("lifeTrial"));
        mvc.perform(post(owners + "/" + employeeId + "/reset-password").header("token", platform))
                .andExpect(jsonPath("$.code").value(0));
        mvc.perform(get("/admin/employee/me").header("token", business))
                .andExpect(jsonPath("$.data.role").value("OWNER")).andExpect(jsonPath("$.data.mustChange").value(false));
        mvc.perform(get("/admin/merchant/current").header("token", business).param("shopId", "25"))
                .andExpect(jsonPath("$.data.id").value(shopId));
        mvc.perform(get(shopsApi).header("token", business)).andExpect(status().isForbidden());
        // 店长停用期间不能换票，重新启用不会恢复旧令牌。
        for (boolean enabled : List.of(false, true)) {
            mvc.perform(put(owners + "/" + employeeId + "/status").header("token", platform)
                    .contentType(json).content("{\"enabled\":" + enabled + "}")).andExpect(jsonPath("$.code").value(1));
            mvc.perform(get("/admin/employee/me").header("token", business)).andExpect(status().isUnauthorized());
            if (!enabled) mvc.perform(post(base + "enter").header(header, token)).andExpect(jsonPath("$.success").value(false));
        }
        var again = mvc.perform(post(base + "enter").header(header, token)).andExpect(jsonPath("$.success").value(true)).andReturn();
        String active = mapper.readTree(again.getResponse().getContentAsByteArray()).get("data").get("token").asString();
        mvc.perform(post(base + "logout").header(header, token)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get("/admin/employee/me").header("token", active)).andExpect(status().isUnauthorized());
        // 只清理本用例创建的记录，避免影响审核日志和目录总量断言。
        takeout.update("DELETE FROM life_employee WHERE merchant_id=?", shopId);
        takeout.update("DELETE FROM life_merchant WHERE shop_id=?", shopId);
        // 模拟平台直接开通，认证店铺也不需要管理员填另一个用户名。
        mvc.perform(post(shopsApi + "/" + shopId + "/takeout").header("token", platform).contentType(json).content("{}"))
                .andExpect(jsonPath("$.code").value(1)).andExpect(jsonPath("$.data.initialPassword").doesNotExist());
        mvc.perform(get(owners).header("token", platform)).andExpect(jsonPath("$.data[0].linked").value(true));
        takeout.update("DELETE FROM life_employee WHERE merchant_id=?", shopId);
        takeout.update("DELETE FROM life_merchant WHERE shop_id=?", shopId);
        takeout.update("DELETE FROM life_audit WHERE merchant_id=?", shopId);
        takeout.update("DELETE FROM life_merchant_application WHERE shop_id=?", shopId);
        var params = java.util.Map.of("username", "lifeTrial");
        var ids = review.queryForList("""
                SELECT s.id FROM tb_shop_submission s JOIN tb_merchant_account a ON a.id=s.merchant_id
                WHERE a.username=:username
                """, params, Long.class);
        assertThat(ids).hasSize(2);
        var submissions = java.util.Map.of("ids", ids);
        review.update("DELETE FROM review_moderation_log WHERE kind='shops' AND target_id IN (:ids)", submissions);
        review.update("DELETE FROM tb_shop_submission WHERE id IN (:ids)", submissions);
        review.update("DELETE FROM tb_shop WHERE id=:id", java.util.Map.of("id", shopId));
        review.update("DELETE FROM tb_merchant_account WHERE username=:username", params);
    }
}
