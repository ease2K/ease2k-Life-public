package com.ease2k.life.takeout.service;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.entity.OrderDetail;
import com.ease2k.life.takeout.entity.Orders;
import com.ease2k.life.takeout.entity.ShoppingCart;
import com.ease2k.life.takeout.exception.ReorderException;
import com.ease2k.life.takeout.mapper.CheckoutMapper;
import com.ease2k.life.takeout.mapper.OrderDetailMapper;
import com.ease2k.life.takeout.mapper.ShoppingCartMapper;
import com.ease2k.life.takeout.controller.user.ReorderController;
import com.ease2k.life.takeout.handler.ReorderExceptionHandler;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 模拟同店订单、菜单及购物袋快照，核对部分恢复和确认保护。
 */
class ReorderServiceTest {
    private final OrderQueryService orders = mock(OrderQueryService.class);
    private final OrderDetailMapper details = mock(OrderDetailMapper.class);
    private final ShoppingCartMapper carts = mock(ShoppingCartMapper.class);
    private final CheckoutMapper menu = mock(CheckoutMapper.class);
    private final OrderStock stock = mock(OrderStock.class);
    private final DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    private final ReorderService service = new ReorderService(orders, details, carts,
            new OrderPricingService(menu), beans.getBeanProvider(OrderStock.class));
    private final ShoppingCart existing = ShoppingCart.builder().id(8L).dishId(1L).dishFlavor("辣").number(1).build();

    /**
     * 菜品与套餐同编号，套餐饮品另加两元，另有一款停售商品。
     */
    @BeforeEach
    void setup() {
        beans.registerSingleton("stock", stock);
        BaseContext.setCurrentId(7L);
        MerchantScope.bind(3L);
        when(orders.requireOrder(2L, 7L, false)).thenReturn(Orders.builder().status(Orders.COMPLETED).build());
        when(carts.listByUserId(7L)).thenReturn(List.of(existing));
        when(carts.listByUserIdForUpdate(7L)).thenReturn(List.of(existing));
        when(details.listByOrderIds(List.of(2L))).thenReturn(List.of(
                dish(1, "辣"), dish(2, "原味"), dish(3, "失效"),
                OrderDetail.builder().id(4L).setmealId(1L).dishFlavor("可乐").amount(BigDecimal.TEN).number(1).build(),
                OrderDetail.builder().id(5L).dishId(9L).name("旧菜").amount(BigDecimal.ONE).number(1).build()));
        when(menu.dishesForShare(List.of(1L, 9L))).thenReturn(List.of(
                new CheckoutMapper.DishRow(1L, BigDecimal.TEN, "[\"辣\",\"原味\"]", "面", null)));
        when(menu.setmealsForShare(List.of(1L))).thenReturn(List.of(
                new CheckoutMapper.SetmealRow(1L, BigDecimal.TEN, "可乐", BigDecimal.TWO, true, 1, "套餐", null)));
        when(stock.available(3L)).thenReturn(Map.of("dish1", 3L, "setmeal1", -1L));
    }

    /**
     * 构造同款两份的历史行。
     * @param id 明细编号
     * @param flavor 口味
     * @return 原价一元的明细
     */
    private OrderDetail dish(long id, String flavor) {
        return OrderDetail.builder().id(id).name("面").dishId(1L).dishFlavor(flavor)
                .amount(BigDecimal.ONE).number(2).build();
    }

    /**
     * 避免模拟身份影响后续测试。
     */
    @AfterEach
    void clear() {
        BaseContext.removeCurrentId();
        MerchantScope.bind(null);
    }

    /**
     * 预览不写入，确认后仅追加足量行，保留已有同规格条目及套餐加价。
     */
    @Test
    void mergesOnlyAvailableRows() {
        var lines = service.preview(2L);
        assertThat(lines.getFirst().previous()).isEqualTo(100);
        assertThat(lines.getFirst().price()).isEqualTo(1000);
        assertThat(lines.get(1).reason()).contains("库存不足");
        assertThat(lines.get(2).reason()).contains("口味");
        assertThat(lines.get(3).price()).isEqualTo(1200);
        assertThat(lines.getLast().reason()).contains("停售");
        verify(carts, never()).insertBatch(any());
        verify(carts, never()).updateBatch(anyLong(), any());
        service.confirm(2L, lines);
        verify(carts).updateBatch(eq(7L), argThat(rows -> rows.size() == 1
                && rows.getFirst().getId() == 8L && rows.getFirst().getNumber() == 3));
        verify(carts).insertBatch(argThat(rows -> rows.size() == 1 && "可乐".equals(rows.getFirst().getDishFlavor())));
        verify(carts, never()).DeleteByUserId(any());
    }

    /**
     * 无库存组件时，独立外卖按菜单复购，绑定门店则不能假定库存充足。
     */
    @Test
    void distinguishesStandaloneFromMissingShopStock() {
        var standalone = new ReorderService(orders, details, carts, new OrderPricingService(menu),
                new DefaultListableBeanFactory().getBeanProvider(OrderStock.class));
        assertThat(standalone.preview(2L).getFirst().reason()).contains("确认库存");
        MerchantScope.bind(null);
        assertThat(standalone.preview(2L).getFirst().reason()).isNull();
    }

    /**
     * 模拟售罄、缺少库存、价格变化和重复确认，旧预览不得写入。
     */
    @Test
    void rejectsStaleSnapshots() {
        var lines = service.preview(2L);
        when(stock.available(3L)).thenReturn(Map.of("dish1", 0L));
        var sold = service.preview(2L);
        assertThat(sold.getFirst().reason()).contains("售罄");
        assertThat(sold.get(3).reason()).contains("确认库存");
        assertThatThrownBy(() -> service.confirm(2L, sold)).isInstanceOf(ReorderException.class);
        assertThatThrownBy(() -> service.confirm(2L, lines)).isInstanceOf(ReorderException.class);
        when(stock.available(3L)).thenReturn(Map.of("dish1", 3L, "setmeal1", -1L));
        existing.setNumber(3);
        assertThatThrownBy(() -> service.confirm(2L, lines)).isInstanceOf(ReorderException.class);
        existing.setNumber(1);
        when(menu.dishesForShare(List.of(1L, 9L))).thenReturn(List.of(
                new CheckoutMapper.DishRow(1L, BigDecimal.ONE, "[\"辣\",\"原味\"]", "面", null)));
        assertThatThrownBy(() -> service.confirm(2L, lines)).isInstanceOf(ReorderException.class);
        verify(carts, never()).insertBatch(any());
        verify(carts, never()).updateBatch(anyLong(), any());
    }

    /**
     * 模拟未完成订单和篡改后的空确认，校验顾客接口响应及写入边界。
     * @throws Exception 模拟请求失败
     */
    @Test
    void rejectsInvalidConfirmation() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new ReorderController(service))
                .setControllerAdvice(new ReorderExceptionHandler()).build();
        mvc.perform(post("/user/order/2/reorder/preview"))
                .andExpect(jsonPath("$.data[0].price").value(1000));
        mvc.perform(post("/user/order/2/reorder/confirm").contentType("application/json").content("[]"))
                .andExpect(jsonPath("$.code").value(0));
        when(orders.requireOrder(2L, 7L, false)).thenReturn(Orders.builder().status(Orders.CONFIRMED).build());
        mvc.perform(post("/user/order/2/reorder/preview")).andExpect(jsonPath("$.code").value(0));
        verify(carts, never()).insertBatch(any());
        verify(carts, never()).updateBatch(anyLong(), any());
    }
}
