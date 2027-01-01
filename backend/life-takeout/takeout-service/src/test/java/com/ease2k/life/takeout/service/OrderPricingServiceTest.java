package com.ease2k.life.takeout.service;

import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.entity.ShoppingCart;
import com.ease2k.life.takeout.exception.OrderBusinessException;
import com.ease2k.life.takeout.mapper.CheckoutMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 验证口味配置解析与业务错误转换。
 */
class OrderPricingServiceTest {
    /**
     * 模拟同一菜品先后返回正常和损坏的口味配置。
     */
    @Test
    void validatesFlavorConfiguration() {
        var mapper = mock(CheckoutMapper.class);
        var pricing = new OrderPricingService(mapper);
        var item = ShoppingCart.builder().dishId(1L).number(1).dishFlavor("微辣").build();
        when(mapper.dishesForShare(List.of(1L)))
                .thenReturn(List.of(new CheckoutMapper.DishRow(1L, BigDecimal.TEN, "[\"微辣\"]", "面", null)))
                .thenReturn(List.of(new CheckoutMapper.DishRow(1L, BigDecimal.TEN, "[", "面", null)));

        var cart = List.of(item);
        pricing.refreshItems(cart);
        assertThat(item.getAmount()).isEqualByComparingTo(BigDecimal.TEN);
        assertThatThrownBy(() -> pricing.refreshItems(cart))
                .isInstanceOf(OrderBusinessException.class)
                .hasMessage(MessageConstant.DISH_FLAVOR_CONFIG_ERROR.formatted("面"));
    }
}
