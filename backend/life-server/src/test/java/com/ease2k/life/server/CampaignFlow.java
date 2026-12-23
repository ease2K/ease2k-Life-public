package com.ease2k.life.server;

import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 在新开通的四号店演练活动生命周期，让真实下单流程复用后台发布的券。
 * @param flow 回环 HTTP 测试客户端
 * @param owner 四号店店长令牌
 */
record CampaignFlow(FulfilmentFlow flow, String owner) {
    private static final String PATH = "/admin/campaigns";
    private static final String SHOP = "/voucher/delivery/shop/4";
    private static final String CLAIM = "/voucher/delivery/claim/";
    private static final JsonMapper JSON = new JsonMapper();
    private static final String DRAFT = """
            {"title":"午餐券","minimum":2000,"discount":300,"quantity":5,"budget":899,
             "starts":"2020-01-01T00:00","expires":"2099-01-01T00:00"}
            """;

    /**
     * 读取本店最新活动。
     * @return 当前页首条记录
     * @throws Exception 查询失败
     */
    JsonNode latest() throws Exception {
        return flow.call("GET", PATH, owner, "", true).required("records").required(0);
    }

    /**
     * 按页面加载时的内容发起状态变更。
     * @param row 原始活动
     * @param action 操作码
     * @param user 店长令牌
     * @param success 预期是否成功
     * @throws Exception 请求失败
     */
    private void change(JsonNode row, String action, String user, boolean success) throws Exception {
        String body = JSON.createObjectNode().put("expected", row.required("expected").asString()).toString();
        flow.call("POST", PATH + "/" + row.required("id").asLong() + "/" + action, user, body, success);
    }

    /**
     * 同时核对不同店长、过期页面、预算上限、重复领取和暂停后恢复。
     * @param customer 参与下单的点评顾客
     * @param other 另一门店店长
     * @param rival 第二名顾客
     * @return 后续下单使用的券编号
     * @throws Exception 请求失败
     */
    long publish(String customer, String other, String rival) throws Exception {
        flow.call("POST", PATH, owner, DRAFT.replace("899", "299"), false);
        // 已发布的未来活动在开始前不可领，提前停发后不可恢复。
        long future = flow.call("POST", PATH, owner, DRAFT.replace("2020-", "2098-"), true).asLong();
        change(latest(), "publish", owner, true);
        assertThat(latest().required("status").asString()).isEqualTo("SCHEDULED");
        flow.call("POST", CLAIM + future, customer, "", false);
        change(latest(), "stop", owner, true);
        long id = flow.call("POST", PATH + "?shopId=25", owner, DRAFT, true).asLong();
        var original = latest();
        assertThat(original.required("status").asString()).isEqualTo("DRAFT");
        assertThat(original.required("capacity").asInt()).isEqualTo(2);
        assertThat(flow.call("GET", SHOP, "", "", true).size()).isZero();
        flow.call("POST", CLAIM + id, customer, "", false);
        change(original, "publish", other, false);
        var edit = JSON.createObjectNode().put("expected", original.required("expected").asString());
        edit.set("input", JSON.readTree(DRAFT.replace("午餐券", "番茄面满减")));
        flow.call("PUT", PATH + "/" + id, owner, edit.toString(), true);
        change(original, "publish", owner, false);
        change(latest(), "publish", owner, true);
        var active = latest();
        assertThat(active.required("status").asString()).isEqualTo("ACTIVE");
        edit.put("expected", active.required("expected").asString());
        flow.call("PUT", PATH + "/" + id, owner, edit.toString(), false);
        assertThat(flow.call("GET", SHOP, "", "", true).at("/0/title").asString()).isEqualTo("番茄面满减");
        flow.call("POST", CLAIM + id, customer, "", true);
        change(active, "pause", owner, true);
        assertThat(latest().required("status").asString()).isEqualTo("PAUSED");
        flow.call("POST", CLAIM + id, rival, "", false);
        assertThat(flow.call("GET", SHOP, "", "", true).size()).isZero();
        assertThat(flow.call("GET", SHOP, customer, "", true).at("/0/state").asString()).isEqualTo("AVAILABLE");
        change(latest(), "resume", owner, true);
        change(latest(), "stop", owner, true);
        change(latest(), "resume", owner, false);
        flow.call("POST", CLAIM + id, rival, "", false);
        // 停发后原顾客仍可确认领取结果，随后在真实订单中锁券和返券。
        flow.call("POST", CLAIM + id, customer, "", true);
        assertThat(latest().required("claimed").asInt()).isOne();
        return id;
    }

    /**
     * 两名顾客同时竞争唯一名额，分别覆盖张数上限和不足两张的预算。
     * @param customer 第一位顾客
     * @param rival 第二位顾客
     * @throws Exception 请求或线程同步失败
     */
    void compete(String customer, String rival) throws Exception {
        for (String input : List.of(DRAFT.replace("899", "599"), DRAFT.replace("\"quantity\":5", "\"quantity\":1"))) {
            long id = flow.call("POST", PATH, owner, input, true).asLong();
            change(latest(), "publish", owner, true);
            var start = new CyclicBarrier(2);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var attempts = List.of(customer, rival).stream().map(token -> pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return flow.send("POST", CLAIM + id, token, "", "authorization").required("success").asBoolean();
                })).toList();
                boolean first = attempts.getFirst().get();
                assertThat(first).isNotEqualTo(attempts.getLast().get());
                flow.call("POST", CLAIM + id, first ? customer : rival, "", true);
            }
            var result = latest();
            assertThat(result.required("status").asString()).isEqualTo("EXHAUSTED");
            assertThat(result.required("claimed").asInt()).isOne();
            assertThat(flow.db().queryForObject("SELECT COUNT(*) FROM life_coupon_claim WHERE coupon_id=?", Long.class, id))
                    .isOne();
        }
    }
}
