package com.ease2k.life.server;

import com.ease2k.life.takeout.entity.OrderDetail;
import com.ease2k.life.takeout.service.OrderStock;
import java.util.Objects;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 在写入订单明细前处理正常缺货，避免持有库存锁时触发 JDBC 首次异常初始化。
 */
@Service
@RequiredArgsConstructor
public class MerchantOrderStock implements OrderStock {
    // 与单次购物袋导入上限一致，多次追加的商品继续分批处理。
    private static final int LOCK_BATCH_SIZE = 100;
    private final JdbcTemplate db;

    /**
     * 与门店菜单使用相同的库存键，预览不锁库存，下单时仍执行锁定校验。
     * @param shop 已核验的门店
     * @return 当前门店各商品可售份数
     */
    @Override
    public Map<String, Long> available(long shop) {
        var result = new HashMap<String, Long>();
        db.query("SELECT kind,product_id,available FROM life_stock WHERE merchant_id=?", row -> {
            result.put(row.getString(1) + row.getLong(2), row.getLong(3));
        }, shop);
        return result;
    }

    /**
     * 单笔取消与补偿共用回补锁序，调用方必须持有订单行锁。
     * @param orderId 订单编号
     */
    @Override
    @Transactional(transactionManager = "transactionManager", propagation = Propagation.MANDATORY)
    public void lockForReturn(long orderId) {
        lockForReturn(List.of(orderId));
    }

    /**
     * 在 life_return 触发前按门店、菜品先于套餐、商品编号升序锁住实际预扣行。
     * @param orderIds 当前事务已锁定的订单编号
     */
    @Override
    @Transactional(transactionManager = "transactionManager", propagation = Propagation.MANDATORY)
    public void lockForReturn(List<Long> orderIds) {
        if (orderIds.isEmpty()) return;
        var groups = new TreeMap<Long, TreeMap<String, TreeSet<Long>>>();
        String sql = "SELECT DISTINCT merchant_id, kind, product_id FROM life_reservation WHERE order_id IN ("
                + String.join(",", Collections.nCopies(orderIds.size(), "?")) + ")";
        for (var row : db.queryForList(sql, orderIds.toArray())) {
            // 门店和商品编号共同确定回补锁的范围，缺失时中止事务。
            long shop = ((Number) Objects.requireNonNull(row.get("merchant_id"))).longValue();
            String kind = (String) row.get("kind");
            long product = ((Number) Objects.requireNonNull(row.get("product_id"))).longValue();
            groups.computeIfAbsent(shop, ignored -> new TreeMap<>())
                    .computeIfAbsent(kind, ignored -> new TreeSet<>()).add(product);
        }
        groups.forEach((shop, kinds) -> kinds.forEach((kind, products) -> {
            var ids = new ArrayList<>(products);
            for (int start = 0; start < ids.size(); start += LOCK_BATCH_SIZE) {
                var batch = ids.subList(start, Math.min(start + LOCK_BATCH_SIZE, ids.size()));
                var args = new ArrayList<Object>(batch.size() + 2);
                args.add(shop);
                args.add(kind);
                args.addAll(batch);
                db.queryForList("SELECT product_id FROM life_stock FORCE INDEX (PRIMARY) "
                        + "WHERE merchant_id=? AND kind=? AND product_id IN ("
                        + String.join(",", Collections.nCopies(batch.size(), "?"))
                        + ") ORDER BY product_id FOR UPDATE", args.toArray());
            }
        }));
    }

    /**
     * 同款不同口味共享库存。按菜品、套餐及编号顺序锁定，保持明细展示顺序不变。
     * @param shop 下单门店
     * @param details 订单明细
     * @throws StockException 商品库存不足或记录缺失
     */
    @Override
    @Transactional(transactionManager = "transactionManager", propagation = Propagation.MANDATORY)
    public void check(long shop, List<OrderDetail> details) {
        // 单行购物袋不需要分类、汇总和排序。
        if (details.size() == 1) {
            var item = details.getFirst();
            boolean dish = item.getDishId() != null;
            checkItem(shop, dish ? "dish" : "setmeal", dish ? item.getDishId() : item.getSetmealId(), item.getNumber());
            return;
        }
        var dishes = new TreeMap<Long, Long>();
        var meals = new TreeMap<Long, Long>();
        for (var detail : details) {
            boolean dish = detail.getDishId() != null;
            (dish ? dishes : meals).merge(dish ? detail.getDishId() : detail.getSetmealId(),
                    detail.getNumber().longValue(), Long::sum);
        }
        checkGroup(shop, "dish", dishes);
        checkGroup(shop, "setmeal", meals);
    }

    /**
     * 同类商品按主键升序分批锁定。单品沿用点查，大购物袋限制每条 SQL 的参数数量。
     * @param shop 门店编号
     * @param kind 商品类型
     * @param demand 按商品编号排序的总需求
     * @throws StockException 缺少库存记录或任意一种商品库存不足
     */
    private void checkGroup(long shop, String kind, TreeMap<Long, Long> demand) {
        if (demand.isEmpty()) return;
        if (demand.size() == 1) {
            checkItem(shop, kind, demand.firstKey(), demand.firstEntry().getValue());
            return;
        }
        var ids = new ArrayList<>(demand.keySet());
        for (int start = 0; start < ids.size(); start += LOCK_BATCH_SIZE) {
            var batch = ids.subList(start, Math.min(start + LOCK_BATCH_SIZE, ids.size()));
            var args = new ArrayList<Object>(batch.size() + 2);
            args.add(shop);
            args.add(kind);
            args.addAll(batch);
            // 固定复合主键前两列，按第三列做有序范围扫描。仅拼接占位符，商品编号全部绑定。
            String sql = "SELECT product_id,available FROM life_stock FORCE INDEX (PRIMARY) "
                    + "WHERE merchant_id=? AND kind=? AND product_id IN ("
                    + String.join(",", Collections.nCopies(batch.size(), "?")) + ") ORDER BY product_id FOR UPDATE";
            var rows = db.queryForList(sql, args.toArray());
            if (rows.size() != batch.size()) throw new StockException(StockMessageConstant.SHORTAGE);
            for (var row : rows) {
                long product = ((Number) Objects.requireNonNull(row.get("product_id"))).longValue();
                long available = ((Number) Objects.requireNonNull(row.get("available"))).longValue();
                if (available != -1 && available < demand.get(product)) {
                    throw new StockException(StockMessageConstant.SHORTAGE);
                }
            }
        }
    }

    /**
     * 精确匹配复合主键，等待前一事务结束后读取最新库存。-1 表示不限量。
     * @param shop 门店编号
     * @param kind 商品类型
     * @param id 商品编号
     * @param number 本单合计份数
     * @throws StockException 库存不足或记录缺失
     */
    private void checkItem(long shop, String kind, long id, long number) {
        var rows = db.queryForList("SELECT available FROM life_stock WHERE merchant_id=? AND kind=? AND product_id=? FOR UPDATE",
                Long.class, shop, kind, id);
        // 缺失库存不能按无限库存处理，只有 -1 表示不限量。
        Long available = rows.isEmpty() ? null : rows.getFirst();
        if (available == null || (available != -1 && available < number)) {
            throw new StockException(StockMessageConstant.SHORTAGE);
        }
    }
}
