package com.ease2k.life.takeout.service;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.constant.ReorderMessageConstant;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.entity.ShoppingCart;
import com.ease2k.life.takeout.exception.OrderBusinessException;
import com.ease2k.life.takeout.exception.ReorderException;
import com.ease2k.life.takeout.mapper.OrderDetailMapper;
import com.ease2k.life.takeout.mapper.ShoppingCartMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 预览与确认共用订单归属、规格、价格和库存规则。客户端数据仅用于比对。
 */
@Service
@RequiredArgsConstructor
public class ReorderService {
    private final OrderQueryService orders;
    private final OrderDetailMapper details;
    private final ShoppingCartMapper carts;
    private final OrderPricingService pricing;
    private final ObjectProvider<OrderStock> stock;

    /**
     * 一条历史明细的复购结果。
     * @param id 明细编号
     * @param name 商品名称
     * @param flavor 口味或套餐饮品
     * @param quantity 本次希望追加的份数
     * @param existing 购物袋已有同规格份数
     * @param previous 原单价，单位分
     * @param price 当前单价，单位分，失效时为空
     * @param reason 无法加入的原因，可加入时为空
     */
    public record Line(long id, String name, String flavor, int quantity, long existing,
                       long previous, Long price, String reason) {}

    /**
     * 同款不同规格共享库存，仅相同规格合并购物袋行。
     * @param product 类型与商品编号
     * @param flavor 归一化后的规格
     */
    private record Selection(String product, String flavor) {
        /**
         * 将无规格商品的空字符串和空值视为同一规格。
         * @param item 购物袋商品
         * @return 商品规格键
         */
        static Selection of(ShoppingCart item) {
            String key = item.getDishId() == null ? "setmeal" + item.getSetmealId() : "dish" + item.getDishId();
            return new Selection(key, Objects.toString(item.getDishFlavor(), ""));
        }
    }

    /**
     * 预览不写入购物袋，菜单共享锁在请求结束时释放。
     * @param id 历史订单编号
     * @return 按原顺序排列的明细
     * @throws ReorderException 订单状态不允许复购
     */
    @Transactional
    public List<Line> preview(long id) {
        long user = BaseContext.requireCurrentId();
        return plan(id, user, carts.listByUserId(user), new LinkedHashMap<>());
    }

    /**
     * 先锁购物袋再重新计价，重复提交相同预览时已有数量变化会阻止二次追加。
     * @param id 历史订单编号
     * @param expected 顾客已核对的预览
     * @return 最新购物袋
     * @throws ReorderException 预览变化或没有可加入的明细
     */
    @Transactional
    public List<ShoppingCart> confirm(long id, List<Line> expected) {
        long user = BaseContext.requireCurrentId();
        var current = carts.listByUserIdForUpdate(user);
        var changes = new LinkedHashMap<Selection, ShoppingCart>();
        if (!plan(id, user, current, changes).equals(expected)) {
            throw new ReorderException(ReorderMessageConstant.CHANGED);
        }
        if (changes.isEmpty()) throw new ReorderException(ReorderMessageConstant.EMPTY);
        var inserts = new ArrayList<ShoppingCart>();
        var updates = new ArrayList<ShoppingCart>();
        for (var item : changes.values()) {
            (item.getId() == null ? inserts : updates).add(item);
        }
        if (!updates.isEmpty()) carts.updateBatch(user, updates);
        if (!inserts.isEmpty()) carts.insertBatch(inserts);
        return carts.listByUserIdForUpdate(user);
    }

    /**
     * 按历史顺序分配剩余库存，无法整行恢复时跳过该行，不擅自减少份数。
     * @param id 订单编号
     * @param user 当前用户
     * @param cart 已有购物袋
     * @param changes 仅收集可追加的规格及合并后的目标行
     * @return 逐项核对结果
     * @throws ReorderException 订单尚未结束
     */
    private List<Line> plan(long id, long user, List<ShoppingCart> cart, Map<Selection, ShoppingCart> changes) {
        var order = orders.requireOrder(id, user, false);
        if (!Orders.COMPLETED.equals(order.getStatus()) && !Orders.CANCELLED.equals(order.getStatus())) {
            throw new ReorderException(ReorderMessageConstant.STATUS);
        }
        var history = details.listByOrderIds(List.of(id));
        var now = LocalDateTime.now();
        var items = history.stream().map(row -> ShoppingCart.builder().userId(user).createTime(now)
                .name(row.getName()).dishId(row.getDishId()).setmealId(row.getSetmealId())
                .dishFlavor(row.getDishFlavor()).number(row.getNumber()).build()).toList();
        var menu = pricing.loadMenu(items);
        Long shop = MerchantScope.current();
        // 独立外卖没有平台库存表。联合部署缺少库存数据时不可按不限量处理。
        Map<String, Long> available = shop == null ? Map.of() : Optional.ofNullable(stock.getIfAvailable())
                .map(s -> s.available(shop)).orElse(Map.of());
        var demand = new HashMap<String, Long>();
        var counts = new HashMap<Selection, Long>();
        var first = new HashMap<Selection, ShoppingCart>();
        for (var row : cart) {
            var key = Selection.of(row);
            first.putIfAbsent(key, row);
            counts.merge(key, row.getNumber().longValue(), Long::sum);
            demand.merge(key.product(), row.getNumber().longValue(), Long::sum);
        }
        var lines = new ArrayList<Line>();
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            var row = history.get(i);
            String reason = null;
            try {
                pricing.refreshItem(item, menu);
            } catch (OrderBusinessException invalid) {
                reason = invalid.getMessage();
            }
            var key = Selection.of(item);
            long limit = available.getOrDefault(key.product(), shop == null ? -1L : -2L);
            if (reason == null && limit != -1) {
                if (limit < 0) reason = ReorderMessageConstant.MISSING;
                else if (limit == 0) reason = ReorderMessageConstant.SOLD_OUT;
                else if (demand.getOrDefault(key.product(), 0L) + row.getNumber() > limit) {
                    reason = ReorderMessageConstant.SHORT;
                }
            }
            lines.add(new Line(row.getId(), item.getName(), item.getDishFlavor(), row.getNumber(),
                    counts.getOrDefault(key, 0L), row.getAmount().movePointRight(2).longValueExact(),
                    item.getAmount() == null ? null : item.getAmount().movePointRight(2).longValueExact(), reason));
            if (reason != null) continue;
            demand.merge(key.product(), row.getNumber().longValue(), Long::sum);
            // 只改第一条同规格记录，其他历史拆分行原样保留。
            var prior = changes.getOrDefault(key, first.get(key));
            if (prior != null) {
                item.setId(prior.getId());
                item.setNumber(Math.addExact(prior.getNumber(), item.getNumber()));
            }
            changes.put(key, item);
        }
        return lines;
    }
}
