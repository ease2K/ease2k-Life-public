package com.ease2k.life.server;

import com.ease2k.life.takeout.entity.OrderDetail;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 用模拟 JDBC 核对锁定顺序和数量，事务与触发器由单体集成测试覆盖。
 */
class MerchantOrderStockTest {
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final MerchantOrderStock stock = new MerchantOrderStock(db);
    private static final String SQL = "SELECT available FROM life_stock WHERE merchant_id=? AND kind=? AND product_id=? FOR UPDATE";

    private static final String PAIR = "SELECT product_id,available FROM life_stock FORCE INDEX (PRIMARY) "
            + "WHERE merchant_id=? AND kind=? AND product_id IN (?,?) ORDER BY product_id FOR UPDATE";

    /**
     * 多店乱序预扣按门店、菜品和套餐、商品编号统一锁定，超过百件拆批。
     */
    @Test
    void locksReturnsInOrder() {
        String sql = "SELECT DISTINCT merchant_id, kind, product_id FROM life_reservation WHERE order_id IN (?,?)";
        var rows = new java.util.ArrayList<Map<String, Object>>();
        rows.add(Map.of("merchant_id", 3L, "kind", "dish", "product_id", 5L));
        rows.add(Map.of("merchant_id", 2L, "kind", "setmeal", "product_id", 1L));
        for (long id = 101; id >= 1; id--) {
            rows.add(Map.of("merchant_id", 2L, "kind", "dish", "product_id", id));
        }
        when(db.queryForList(sql, 7L, 8L)).thenReturn(rows);
        stock.lockForReturn(List.of(7L, 8L));
        var sequence = inOrder(db);
        sequence.verify(db).queryForList(sql, 7L, 8L);
        String single = PAIR.replace(",available", "").replace("?,?", "?");
        String full = single.replace("(?)", "(" + String.join(",", java.util.Collections.nCopies(100, "?")) + ")");
        var args = new java.util.ArrayList<Object>(List.of(2L, "dish"));
        args.addAll(java.util.stream.LongStream.rangeClosed(1, 100).boxed().toList());
        sequence.verify(db).queryForList(full, args.toArray());
        sequence.verify(db).queryForList(single, 2L, "dish", 101L);
        sequence.verify(db).queryForList(single, 2L, "setmeal", 1L);
        sequence.verify(db).queryForList(single, 3L, "dish", 5L);
        verifyNoMoreInteractions(db);
    }

    /**
     * 购物袋逆序且同款有两种口味，库存恰好满足时每种商品只锁一次。
     */
    @Test
    void locksInProductOrder() {
        when(db.queryForList(PAIR, 2L, "dish", 3L, 4L)).thenReturn(List.of(
                Map.of("product_id", 3L, "available", 3L), Map.of("product_id", 4L, "available", -1L)));
        when(db.queryForList(SQL, Long.class, 2L, "setmeal", 3L)).thenReturn(List.of(1L));
        stock.check(2, List.of(OrderDetail.builder().setmealId(3L).number(1).build(),
                OrderDetail.builder().dishId(4L).number(8).build(),
                OrderDetail.builder().dishId(3L).dishFlavor("辣").number(2).build(),
                OrderDetail.builder().dishId(3L).dishFlavor("不辣").number(1).build()));
        var order = inOrder(db);
        order.verify(db).queryForList(PAIR, 2L, "dish", 3L, 4L);
        order.verify(db).queryForList(SQL, Long.class, 2L, "setmeal", 3L);
        verifyNoMoreInteractions(db);
    }

    /**
     * 两种菜品中后一种缺货或缺行，均不能误判为整袋可下单。
     */
    @Test
    void rejectsIncompleteBatch() {
        var items = List.of(OrderDetail.builder().dishId(4L).number(3).build(),
                OrderDetail.builder().dishId(3L).number(1).build());
        Map<String, Object> first = Map.of("product_id", 3L, "available", -1L);
        when(db.queryForList(PAIR, 2L, "dish", 3L, 4L))
                .thenReturn(List.of(first, Map.of("product_id", 4L, "available", 2L)))
                .thenReturn(List.of(first));
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThatThrownBy(() -> stock.check(2, items))
                    .isInstanceOf(StockException.class).hasMessage(StockMessageConstant.SHORTAGE);
        }
    }

    /**
     * 模拟多次加购累计 101 种菜品，核对两次查询的参数边界与顺序。
     */
    @Test
    void splitsAfterHundredProducts() {
        var items = java.util.stream.LongStream.rangeClosed(1, 101)
                .mapToObj(id -> OrderDetail.builder().dishId(id).number(1).build()).toList();
        var rows = java.util.stream.LongStream.rangeClosed(1, 101)
                .mapToObj(id -> Map.<String, Object>of("product_id", id, "available", 1L)).toList();
        var params = new java.util.ArrayList<Object>(List.of(2L, "dish"));
        params.addAll(java.util.stream.LongStream.rangeClosed(1, 100).boxed().toList());
        String full = PAIR.replace("?,?", String.join(",", java.util.Collections.nCopies(100, "?")));
        String last = PAIR.replace("?,?", "?");
        when(db.queryForList(full, params.toArray())).thenReturn(rows.subList(0, 100));
        when(db.queryForList(last, 2L, "dish", 101L)).thenReturn(rows.subList(100, 101));
        stock.check(2, items.reversed());
        var order = inOrder(db);
        order.verify(db).queryForList(full, params.toArray());
        order.verify(db).queryForList(last, 2L, "dish", 101L);
        verifyNoMoreInteractions(db);
    }

    /**
     * 单行足够但合计不足，或者库存记录缺失，都应直接产生缺货业务异常。
     */
    @Test
    void rejectsShortOrMissingStock() {
        var item = OrderDetail.builder().dishId(3L).number(1).build();
        when(db.queryForList(SQL, Long.class, 2L, "dish", 3L)).thenReturn(List.of(1L)).thenReturn(List.of());
        for (int attempt = 0; attempt < 2; attempt++) {
            assertThatThrownBy(() -> stock.check(2, List.of(item, item)))
                    .isInstanceOf(StockException.class).hasMessage(StockMessageConstant.SHORTAGE);
        }
    }
}
