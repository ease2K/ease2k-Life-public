package com.ease2k.life.server;

import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.constant.OrderDeliveryMessageConstant;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 在隔离双库中通过回环 HTTP 验证新店履约，客户端自动保存点餐 Cookie。
 * @param http 本次场景专用客户端
 * @param port 服务随机端口
 * @param db 外卖库，用于准备活动和核对持久化结果
 */
record FulfilmentFlow(HttpClient http, int port, JdbcTemplate db) {
    private static final JsonMapper JSON = new JsonMapper();
    private static final String SETTINGS = "/admin/merchant/settings";
    private static final String QUOTE = "/user/order/quote?shopId=4";
    private static final String SERVICE = "/admin/platform/shops/4/takeout";

    /**
     * 区分点评和外卖的响应契约，失败时只报告路径与业务提示。
     * @param method 请求方法
     * @param path 接口路径
     * @param token 对应身份凭据，公开请求传空串
     * @param body 请求体，无参数时传空串
     * @param success 预期业务结果
     * @return 成功数据或对应业务端的失败提示
     * @throws Exception 请求或解析失败
     */
    JsonNode call(String method, String path, String token, String body, boolean success) throws Exception {
        boolean admin = path.startsWith("/admin/");
        boolean review = path.startsWith("/shop/") || path.startsWith("/voucher/") || path.equals("/user/login");
        var result = send(method, path, token, body, admin ? "token" : review ? "authorization" : "authentication");
        if (review) {
            assertThat(result.required("success").asBoolean()).as("%s %s", path, result.get("errorMsg")).isEqualTo(success);
        } else {
            assertThat(result.required("code").asInt()).as("%s %s", path, result.get("msg")).isEqualTo(success ? 1 : 0);
        }
        return success ? result.path("data") : result.required(review ? "errorMsg" : "msg");
    }

    /**
     * 发送请求并验证传输层结果，供履约流程和并发压测共用。
     * @param method 请求方法
     * @param path 接口路径
     * @param token 接口凭据
     * @param body 请求正文
     * @param header 身份请求头名
     * @return 业务响应
     * @throws Exception 请求或解析失败
     */
    JsonNode send(String method, String path, String token, String body, String header) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .method(method, body.isEmpty() ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        // 诊断批次只传递样本序号，便于关联服务端各阶段，不记录会话内容。
        Integer sample = LoadDiagnostics.SAMPLE.get();
        if (sample != null) request.header("X-Life-Sample", sample.toString());
        if (!token.isEmpty()) {
            request.header(header, token);
        }
        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    /**
     * 模拟两次同时提交同一购物袋，只有一笔可以成功，另一笔必须明确提示空购物车。
     * @param user 顾客会话
     * @param payload 两次完全一致的下单参数
     * @return 唯一成功的订单
     * @throws Exception 同步、提交或解析失败
     */
    private JsonNode submitTwice(String user, String payload) throws Exception {
        var start = new java.util.concurrent.CyclicBarrier(2);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
             var peer = db.getDataSource().getConnection();
             var query = peer.createStatement()) {
            // 模拟另一笔下单已取得门店共享锁，即使两个 HTTP 请求错峰也能检出锁升级。
            peer.setAutoCommit(false);
            try (var row = query.executeQuery("SELECT enabled FROM life_merchant WHERE shop_id=4 FOR SHARE")) {
                assertThat(row.next()).isTrue();
                assertThat(row.getBoolean(1)).isTrue();
            }
            java.util.concurrent.Callable<JsonNode> submit = () -> {
                start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return send("POST", "/user/order/submit?shopId=4", user, payload, "authentication");
            };
            var first = pool.submit(submit);
            var second = pool.submit(submit);
            var results = java.util.List.of(first.get(), second.get());
            peer.rollback();
            assertThat(results).extracting(r -> r.required("code").asInt()).containsExactlyInAnyOrder(0, 1);
            int winner = results.get(0).required("code").asInt() == 1 ? 0 : 1;
            assertThat(results.get(1 - winner).required("msg").asString()).isEqualTo(MessageConstant.SHOPPING_CART_IS_NULL);
            return results.get(winner).required("data");
        }
    }

    /**
     * 平台为尚未开通的点评店铺创建店长。
     * @param platform 平台令牌
     * @return 一次性初始密码
     * @throws Exception 开通失败
     */
    String open(String platform) throws Exception {
        return call("POST", SERVICE, platform, "{\"username\":\"shop4\"}", true).required("initialPassword").asString();
    }

    /**
     * 通过后台上架一份限量餐品，并验证顾客能看到它。
     * @param owner 店长令牌
     * @return 菜品编号
     * @throws Exception 菜单或库存操作失败
     */
    private long publish(String owner) throws Exception {
        call("POST", "/admin/category", owner, "{\"type\":1,\"name\":\"主食\",\"sort\":1}", true);
        long category = db.queryForObject("SELECT id FROM life_category WHERE merchant_id=4", Long.class);
        call("POST", "/admin/category/status/1?id=" + category, owner, "", true);
        call("POST", "/admin/dish", owner, """
                {"categoryId":%d,"name":"番茄面","price":20,"status":1,"flavors":[]}
                """.formatted(category), true);
        long dish = db.queryForObject("SELECT id FROM life_dish WHERE merchant_id=4", Long.class);
        call("PUT", "/admin/merchant/stock", owner, """
                {"kind":"dish","productId":%d,"expected":-1,"available":1}
                """.formatted(dish), true);
        call("PUT", "/admin/shop/1", owner, "", true);
        var menu = call("GET", "/user/menu?shopId=4", "", "", true);
        assertThat(menu.required("dishes").required(0).required("id").asLong()).isEqualTo(dish);
        return dish;
    }

    /**
     * 校验不合规的配送参数后沿用同一购物袋和券，确认合法请求仍可结算。
     * @param user 顾客会话
     * @param payload 带券的结算参数
     * @param reserved 是否按预约配送下单
     * @return 成功创建的订单
     * @throws Exception 结算失败
     */
    private JsonNode checkout(String user, String payload, boolean reserved) throws Exception {
        // 缺少预约时间或配送方式无效时，不应消耗购物车、最后一份库存和优惠券。
        for (int mode : new int[]{0, 2}) {
            var invalid = JSON.readTree(payload).asObject().put("deliveryStatus", mode);
            assertThat(call("POST", "/user/order/submit?shopId=4", user, invalid.toString(), false).asString())
                    .isEqualTo(mode == 0 ? OrderDeliveryMessageConstant.INVALID_TIME : OrderDeliveryMessageConstant.INVALID_MODE);
        }
        var request = JSON.readTree(payload).asObject().put("deliveryStatus", 0)
                .put("estimatedDeliveryTime", "2020-01-01 12:00:00");
        assertThat(call("POST", "/user/order/submit?shopId=4", user, request.toString(), false).asString())
                .isEqualTo(OrderDeliveryMessageConstant.INVALID_TIME);
        // 首单使用预约配送，第二单兼容未传方式的旧客户端。
        if (reserved) {
            request.put("estimatedDeliveryTime", "2099-01-01 12:00:00");
        } else {
            request.remove("deliveryStatus");
            request.remove("estimatedDeliveryTime");
        }
        // 首单携带试算标识，第二单保留旧请求兼容检查。
        var quote = call("POST", QUOTE, user, request.toString(), true);
        assertThat(quote.at("/fees/total").asLong()).isEqualTo(2400);
        assertThat(quote.at("/fees/discount").asLong()).isEqualTo(300);
        if (reserved) request.put("quoteKey", quote.required("quoteKey").asString());
        return submitTwice(user, request.toString());
    }

    /**
     * 模拟同价改费和旧页面覆盖，核对失效试算回滚锁券，配置只影响后续订单。
     * @param owner 店长会话
     * @param user 顾客会话
     * @param payload 有效的带券请求
     * @throws Exception 接口或断言失败
     */
    private void changeFees(String owner, String user, String payload) throws Exception {
        var previous = call("POST", QUOTE, user, payload, true);
        var rules = call("GET", SETTINGS, owner, "", true).asObject();
        assertThat(rules.required("delivery").asInt()).isEqualTo(600);
        rules.put("minimum", 2001).put("delivery", 500).put("packing", 2);
        call("PUT", SETTINGS, owner, rules.toString(), true);
        call("PUT", SETTINGS, owner, rules.toString(), false);
        assertThat(call("POST", QUOTE, user, payload, false).asString()).contains("0.01");
        rules = call("GET", SETTINGS, owner, "", true).asObject().put("minimum", 2000).put("districts", "420111");
        call("PUT", SETTINGS, owner, rules.toString(), true);
        assertThat(call("POST", QUOTE, user, payload, false).asString()).contains("配送区域");
        rules = call("GET", SETTINGS, owner, "", true).asObject().put("districts", "");
        call("PUT", SETTINGS, owner, rules.toString(), true);
        var stale = JSON.readTree(payload).asObject().put("quoteKey", previous.required("quoteKey").asString());
        assertThat(call("POST", "/user/order/submit?shopId=4", user, stale.toString(), false).asString())
                .isEqualTo(com.ease2k.life.server.constant.CheckoutMessageConstant.CHANGED);
        assertThat(call("POST", QUOTE, user, payload, true).at("/fees/delivery").asInt()).isEqualTo(500);
    }

    /**
     * 同一操作由两个 HTTP 请求同时发起，必须仅一笔成功且另一笔明确拒绝。
     * @param path 评价或回复路径
     * @param token 已认证会话
     * @param body 完全一致的请求
     * @throws Exception 并发请求失败
     */
    private void writeTwice(String path, String token, String body) throws Exception {
        var start = new java.util.concurrent.CyclicBarrier(2);
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> operation = () -> {
                start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return send("POST", path, token, body, path.startsWith("/admin/") ? "token" : "authentication")
                        .required("code").asInt();
            };
            var a = pool.submit(operation);
            var b = pool.submit(operation);
            assertThat(java.util.List.of(a.get(), b.get())).containsExactlyInAnyOrder(1, 0);
        }
    }

    /**
     * 覆盖拒单、非法评分、重复写入、跨店读取和公开字段脱敏。
     * @param owner 本店店长
     * @param other 其他门店账号
     * @param user 下单顾客
     * @param id 订单主键
     * @param rejected 是否已拒单退款
     * @throws Exception 评价链路验证失败
     */
    private void checkReview(String owner, String other, String user, long id, boolean rejected) throws Exception {
        String path = "/user/order/" + id + "/review?shopId=4";
        String input = """
                {"rating":4,"content":"  番茄面很好吃  "}
                """;
        if (rejected) {
            call("POST", path, user, input, false);
            return;
        }
        assertThat(call("GET", path, user, "", true).has("review")).isFalse();
        // 另一位已登录的访客即使知道本店订单编号，也不能抢先发布或查询私人订单接口。
        String guest = call("POST", "/user/user/h5/guest?shopId=4", "", "{\"create\":true}", true)
                .required("token").asString();
        call("GET", path, guest, "", false);
        call("POST", path, guest, input, false);
        call("POST", path.replace("shopId=4", "shopId=25"), user, input, false);
        call("POST", path, user, input.replace("4", "4.5"), false);
        call("POST", path, user, input.replace("番茄面很好吃", " "), false);
        call("POST", path, user, input.replace("番茄面很好吃", "字".repeat(301)), false);
        writeTwice(path, user, input);
        String reply = "/admin/order-reviews/" + id + "/reply";
        String body = """
                {"content":"感谢反馈！"}
                """;
        call("POST", reply + "?shopId=4", other, body, false);
        assertThat(call("GET", "/admin/order-reviews?shopId=4", other, "", true).required("total").asInt()).isZero();
        assertThat(call("GET", "/admin/order-reviews", owner, "", true).at("/records/0/orderId").asString())
                .isEqualTo(String.valueOf(id));
        call("POST", reply, owner, body.replace("感谢反馈！", " "), false);
        writeTwice(reply, owner, body);
        var mine = call("GET", path, user, "", true).required("review");
        assertThat(mine.required("reply").asString()).isEqualTo("感谢反馈！");
        assertThat(mine.required("content").asString()).isEqualTo("番茄面很好吃");
        var page = call("GET", "/shop/4/order-reviews", "", "", true);
        assertThat(page.required("total").asInt()).isOne();
        assertThat(page.required("average").asDouble()).isEqualTo(4);
        var entry = page.at("/records/0");
        assertThat(entry).isEqualTo(mine);
        assertThat(entry.propertyNames()).containsExactlyInAnyOrder("rating", "content", "createdAt", "reply", "repliedAt");
        assertThat(call("GET", "/shop/4/order-reviews?page=2", "", "", true).required("records").size()).isZero();
    }

    /**
     * 首次支付后拒单，复用返还的券再次购买，验证重试及终态。
     * @param owner 店长令牌
     * @param platform 平台令牌
     * @param email 已在临时 Redis 准备验证码的新用户
     * @param other 另一门店管理账号
     * @param rival 参与限量领取的第二位顾客
     * @throws Exception 业务请求失败
     */
    void run(String owner, String platform, String email, String other, String rival) throws Exception {
        long dish = publish(owner);
        String token = call("POST", "/user/login", "", """
                {"email":"%s","code":"123456"}
                """.formatted(email), true).asString();
        assertThat(call("GET", "/shop/4", token, "", true).required("id").asLong()).isEqualTo(4);
        var campaigns = new CampaignFlow(this, owner);
        long coupon = campaigns.publish(token, other, rival);
        String url = call("POST", "/shop/4/takeout", token, "", true).asString();
        assertThat(url).contains("?life=").endsWith("&shopId=4");
        String user = "life:" + url.substring(url.indexOf("?life=") + 6, url.indexOf("&shopId="));
        call("POST", "/user/addressBook?shopId=4", user, """
                {"consignee":"测试","phone":"13800000000","detail":"测试地址","sex":"0"}
                """, true);
        long address = call("GET", "/user/addressBook/list?shopId=4", user, "", true).required(0).required("id").asLong();
        String payload = """
                {"addressBookId":%d,"couponId":%d,"tablewareNumber":0,"tablewareStatus":0,"deliveryStatus":1,"amount":1}
                """.formatted(address, coupon);
        for (boolean reject : new boolean[]{true, false}) {
            call("POST", "/user/shoppingCart/add?shopId=4", user, "{\"dishId\":" + dish + "}", true);
            if (!reject) changeFees(owner, user, payload);
            var order = checkout(user, payload, reject);
            long id = order.required("id").asLong();
            // 20 元商品减 3 元，配送与打包共 7 元，忽略客户端传入的金额。
            assertThat(order.required("orderAmount").asDouble()).isEqualTo(24);
            // 待支付时已锁券，优惠成本仍为零。
            var locked = campaigns.latest();
            assertThat(locked.required("lockedCount").asInt()).isOne();
            assertThat(locked.required("cost").asInt()).isZero();
            // 未支付阶段尚未取得评价资格。
            call("POST", "/user/order/" + id + "/review?shopId=4", user, """
                    {"rating":5,"content":"尚未支付"}
                    """, false);
            call("PUT", SERVICE, platform, "{\"enabled\":false}", false);
            String body = "{\"id\":" + id + "}";
            call("PUT", "/admin/order/confirm", owner, body, false);
            for (int retry = 0; retry < 2; retry++) {
                call("PUT", "/user/order/payment?shopId=4", user,
                        "{\"orderNumber\":\"" + order.required("orderNumber").asString() + "\"}", true);
            }
            if (reject) {
                for (int retry = 0; retry < 2; retry++) {
                    call("PUT", "/admin/order/rejection", owner, """
                            {"id":%d,"rejectionReason":"临时打烊"}
                            """.formatted(id), true);
                }
            } else {
                call("PUT", "/admin/order/complete/" + id, owner, "", false);
                for (String step : new String[]{"confirm", "delivery/" + id, "complete/" + id}) {
                    for (int retry = 0; retry < 2; retry++) {
                        call("PUT", "/admin/order/" + step, owner, step.equals("confirm") ? body : "", true);
                    }
                }
                call("PUT", "/user/order/cancel/" + id + "?shopId=4", user, "", false);
            }
            // 停发后优惠照常核销，拒单退回不再计入支出。
            var metrics = campaigns.latest();
            assertThat(metrics.required("cost").asInt()).isEqualTo(reject ? 0 : 300);
            assertThat(metrics.required("returnedCount").asInt()).isEqualTo(reject ? 1 : 0);
            assertThat(metrics.required("redeemed").asInt()).isEqualTo(reject ? 0 : 1);
            checkReview(owner, other, user, id, reject);
            checkRefund(owner, other, platform, user, id, reject);
            var detail = call("GET", "/user/order/orderDetail/" + id + "?shopId=4", user, "", true);
            assertThat(detail.at("/fees/delivery").asInt()).isEqualTo(reject ? 600 : 500);
            if (!reject) {
                var updated = call("GET", SETTINGS, owner, "", true).asObject().put("delivery", 800);
                call("PUT", SETTINGS, owner, updated.toString(), true);
                var history = call("GET", "/user/order/orderDetail/" + id + "?shopId=4", user, "", true);
                assertThat(history.at("/fees/delivery").asInt()).isEqualTo(500);
                assertThat(history.at("/fees/packing").asInt()).isEqualTo(200);
                assertThat(history.at("/fees/discount").asInt()).isEqualTo(300);
            }
            assertThat(detail.required("payMethod").asInt()).isEqualTo(3);
            assertThat(detail.required("payStatus").asInt()).isEqualTo(reject ? 2 : 1);
            assertThat(detail.required("deliveryStatus").asInt()).isEqualTo(reject ? 0 : 1);
            assertThat(detail.required("status").asInt()).isEqualTo(reject ? 6 : 5);
            assertThat(db.queryForObject("SELECT available FROM life_stock WHERE merchant_id=4", Integer.class))
                    .isEqualTo(reject ? 1 : 0);
            assertThat(db.queryForObject("SELECT state FROM life_coupon_claim WHERE coupon_id=?", String.class, coupon))
                    .isEqualTo(reject ? "RETURNED" : "USED");
            assertThat(db.queryForObject("SELECT COUNT(*) FROM life_reservation WHERE order_id=?", Integer.class, id)).isZero();
        }
        assertThat(db.queryForObject("SELECT COUNT(*) FROM life_orders WHERE merchant_id=4", Integer.class)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM life_audit WHERE merchant_id=4 AND action='REFUND' "
                + "AND actor_id IS NOT NULL", Integer.class)).isOne();
        campaigns.compete(token, rival);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM life_audit WHERE merchant_id=4 AND action='CAMPAIGN_STOP' "
                + "AND actor_id IS NOT NULL AND target_id=?", Long.class, coupon)).isOne();
        call("PUT", SERVICE, platform, "{\"enabled\":false}", true);
        assertThat(call("GET", "/shop/4/order-reviews", "", "", true).required("total").asInt()).isZero();
    }

    /**
     * 验证跨店拦截、金额边界、商家拒绝后申诉和并发裁决只生效一次。
     * @param owner 店长
     * @param other 其他门店店长
     * @param platform 平台账号
     * @param user 下单顾客
     * @param id 订单主键
     * @param cancelled 已拒单退款
     * @throws Exception 回环请求失败
     */
    private void checkRefund(String owner, String other, String platform, String user, long id, boolean cancelled)
            throws Exception {
        String base = "/user/order/" + id + "/refund";
        String path = base + "?shopId=4";
        String merchant = "/admin/refunds/" + id + "/decision";
        String arbitration = "/admin/platform/refunds/" + id + "/decision";
        String apply = "{\"amount\":\"3.25\",\"reason\":\"漏送配菜\"}";
        String approve = "{\"decision\":\"APPROVE\",\"note\":\"已核实\"}";
        String reject = "{\"decision\":\"REJECT\",\"note\":\"请补充说明\"}";
        String appeal = "{\"reason\":\"已补充说明\"}";
        if (!cancelled) {
            for (String invalid : new String[]{"0", "-1", "24.01", "0.001"}) {
                call("POST", path, user, apply.replace("3.25", invalid), false);
            }
        }
        call("POST", path, user, apply, !cancelled);
        if (cancelled) return;
        call("POST", path, user, apply, false);
        call("PUT", SERVICE, platform, "{\"enabled\":false}", false);
        call("POST", base + "/appeal?shopId=4", user, appeal, false);
        call("POST", merchant, other, approve, false);
        call("POST", arbitration, platform, approve, false);
        assertThat(call("GET", "/admin/refunds", other, "", true).required("total").asInt()).isZero();
        assertThat(call("GET", "/admin/refunds", owner, "", true).at("/records/0/state").asString()).isEqualTo("PENDING");
        call("POST", merchant, owner, reject, true);
        call("POST", merchant, owner, approve, false);
        assertThat(call("GET", path, user, "", true).required("state").asString()).isEqualTo("REJECTED");
        call("POST", base + "/appeal?shopId=4", user, appeal, true);
        call("POST", base + "/appeal?shopId=4", user, appeal, false);
        assertThat(call("GET", "/admin/platform/refunds", platform, "", true).at("/records/0/state").asString())
                .isEqualTo("APPEALED");
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var gate = new java.util.concurrent.CyclicBarrier(2);
            java.util.concurrent.Callable<Integer> decide = () -> {
                gate.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return send("POST", arbitration, platform, approve, "token").required("code").asInt();
            };
            var first = pool.submit(decide);
            var second = pool.submit(decide);
            assertThat(java.util.List.of(first.get(), second.get())).containsExactlyInAnyOrder(0, 1);
        }
        call("POST", arbitration, platform, reject, false);
        var result = call("GET", path, user, "", true);
        assertThat(result.required("state").asString()).isEqualTo("REFUNDED");
        assertThat(result.required("amount").asDouble()).isEqualTo(3.25);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM life_audit WHERE target_id=? AND action='APPEAL_APPROVE'",
                Integer.class, id)).isOne();
    }
}
