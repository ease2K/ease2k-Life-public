package com.ease2k.life.server;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.server.constant.CheckoutMessageConstant;
import com.ease2k.life.server.exception.CheckoutException;
import com.ease2k.life.takeout.vo.OrderFees;
import com.ease2k.life.takeout.vo.OrderVO;
import java.util.List;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 每次修改追加一条完整的经营规则。审计主键是版本，目标编号是修改前最后一笔订单。
 * 历史版本参与账单展示，必须随订单保留并一起备份。
 */
@Service
@RequiredArgsConstructor
public class StoreSettings {
    private final JdbcTemplate db;
    private static final String HISTORY = """
            SELECT id,target_id,detail FROM life_audit
            WHERE merchant_id=? AND action='STORE_RULES_V1'
            """;

    /**
     * 读取最新版本。下单在首次普通读之前已经对门店加共享锁。
     * @param shop 当前门店
     * @return 最新规则或原有默认计价
     */
    public StoreRules read(long shop) {
        return db.query(HISTORY + " ORDER BY id DESC LIMIT 1", (rs, row) ->
                decode(rs.getLong("id"), rs.getString("detail")), shop)
                .stream().findFirst().orElse(StoreRules.DEFAULT);
    }

    /**
     * 门店排他锁等待在途下单提交，同时阻止下一笔订单分配编号。
     * 同一边界连续调整多次，以最后写入的版本为准。
     * @param rules 店长确认的规则
     * @throws CheckoutException 配置无效或有其他人先保存
     */
    @Transactional(transactionManager = "transactionManager")
    public void update(StoreRules rules) {
        rules.validate();
        long shop = MerchantScope.current();
        db.queryForObject("SELECT shop_id FROM life_merchant WHERE shop_id=? FOR UPDATE", Long.class, shop);
        if (!rules.version().equals(read(shop).version())) throw new CheckoutException(CheckoutMessageConstant.CONFLICT);
        Long last = db.queryForObject("SELECT COALESCE(MAX(id),0) FROM life_orders WHERE merchant_id=?", Long.class, shop);
        // V1 固定六列，时间与区县由白名单校验，空区县保留末尾分隔符。
        String detail = String.join("|", rules.minimum().toString(), rules.delivery().toString(),
                rules.packing().toString(), rules.opens(), rules.closes(), rules.districts());
        db.update("""
                INSERT INTO life_audit(merchant_id,actor_id,action,target_id,detail)
                VALUES(?,@life_actor,'STORE_RULES_V1',?,?)
                """, shop, last, detail);
    }

    /**
     * 解析 V1 规则，异常记录不能静默回退到默认费用。
     * @param version 审计主键
     * @param detail 完整规则
     * @return 该版本规则
     */
    private StoreRules decode(long version, String detail) {
        var fields = detail.split("[|]", -1);
        var rules = new StoreRules(version, Integer.valueOf(fields[0]), Integer.valueOf(fields[1]),
                Integer.valueOf(fields[2]), fields[3], fields[4], fields[5]);
        rules.validate();
        return rules;
    }

    /**
     * 每页一次查询，取严格早于订单编号的最后一版配送费。
     * 商品、打包费、实付均取订单快照，退券后仍可还原原优惠。
     * @param orders 已在本店鉴权的订单
     */
    public void attachFees(List<OrderVO> orders) {
        if (orders.isEmpty()) return;
        long max = orders.stream().mapToLong(OrderVO::getId).max().orElseThrow();
        var rates = new TreeMap<Long, Integer>();
        db.query(HISTORY + " AND target_id<? ORDER BY id", rs -> {
            rates.put(rs.getLong("target_id"), decode(rs.getLong("id"), rs.getString("detail")).delivery());
        }, MerchantScope.current(), max);
        for (var order : orders) {
            var rate = rates.lowerEntry(order.getId());
            // 早期导入的历史数据可能没有明细，此时不反推优惠。
            if (order.getOrderDetailList().isEmpty()) continue;
            long subtotal = order.getOrderDetailList().stream()
                    .mapToLong(item -> item.getAmount().movePointRight(2).longValueExact() * item.getNumber()).sum();
            long packing = order.getPackAmount() * 100L;
            long total = order.getAmount().movePointRight(2).longValueExact();
            long delivery = rate == null ? StoreRules.DEFAULT.delivery() : rate.getValue();
            order.setFees(new OrderFees(subtotal, delivery, packing, subtotal + delivery + packing - total, total));
        }
    }
}
