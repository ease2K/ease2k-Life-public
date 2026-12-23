package com.ease2k.life.takeout.service.impl;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.constant.StatusConstant;
import com.ease2k.life.takeout.controller.user.OrderController;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.dto.OrdersSubmitDTO;
import com.ease2k.life.takeout.entity.AddressBook;
import com.ease2k.life.takeout.entity.ShoppingCart;
import com.ease2k.life.takeout.mapper.AddressBookMapper;
import com.ease2k.life.takeout.mapper.CheckoutMapper;
import com.ease2k.life.takeout.mapper.OrderDetailMapper;
import com.ease2k.life.takeout.mapper.OrderMapper;
import com.ease2k.life.takeout.mapper.ShoppingCartMapper;
import com.ease2k.life.takeout.messaging.OrderEventService;
import com.ease2k.life.takeout.messaging.OrderMessages;
import com.ease2k.life.takeout.service.OrderPricingService;
import com.ease2k.life.takeout.service.OrderQueryService;
import com.ease2k.life.takeout.service.OrderService;
import com.ease2k.life.takeout.service.ShopStatusService;
import com.ease2k.life.takeout.vo.OrderQuoteVO;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 验证独立外卖部署可按原费用规则返回结算试算。
 */
@ExtendWith(MockitoExtension.class)
class OrderQuoteTest {
    private static final long USER_ID = 7L;
    private static final long DISH_ID = 21L;

    @Mock private AddressBookMapper addresses;
    @Mock private ShoppingCartMapper carts;
    @Mock private CheckoutMapper menu;
    private OrderServiceImpl orders;

    /**
     * 用真实价格服务计算商品，隔离用户、地址和菜单数据库访问。
     */
    @BeforeEach
    void prepare() {
        var orderMapper = mock(OrderMapper.class);
        var detailMapper = mock(OrderDetailMapper.class);
        orders = new OrderServiceImpl(orderMapper, detailMapper, addresses, carts,
                new OrderMessages(event -> {}, java.util.Optional.empty()), mock(OrderEventService.class),
                null, new OrderPricingService(menu), new OrderQueryService(orderMapper, detailMapper), null);
        BaseContext.setCurrentId(USER_ID);
        MerchantScope.bind(null);
    }

    /**
     * 验证两份商品按原配送和打包费用汇总，试算不需要 Life 专用服务。
     */
    @Test
    void quotesStandaloneTakeoutFees() {
        when(addresses.getById(3L, USER_ID)).thenReturn(AddressBook.builder().id(3L).build());
        when(carts.listByUserId(USER_ID)).thenReturn(List.of(ShoppingCart.builder()
                .id(9L).userId(USER_ID).dishId(DISH_ID).number(2).amount(BigDecimal.TEN).name("商品").build()));
        when(menu.dishesForShare(List.of(DISH_ID))).thenReturn(List.of(
                new CheckoutMapper.DishRow(DISH_ID, BigDecimal.TEN, null, "商品", "image")));

        var request = new OrdersSubmitDTO();
        request.setAddressBookId(3L);
        request.setDeliveryStatus(1);
        OrderQuoteVO quote = orders.quoteOrder(request);

        assertThat(quote.fees().subtotal()).isEqualTo(2000);
        assertThat(quote.fees().delivery()).isEqualTo(600);
        assertThat(quote.fees().packing()).isEqualTo(200);
        assertThat(quote.fees().discount()).isZero();
        assertThat(quote.fees().total()).isEqualTo(2800);
        assertThat(quote.quoteKey()).isNotBlank();
    }

    /**
     * 验证独立版控制器公开结算路由并返回服务端费用结构。
     * @throws Exception 请求分发或 JSON 响应校验失败
     */
    @Test
    void exposesQuoteRouteForStandaloneBackend() throws Exception {
        OrderService orderService = mock(OrderService.class);
        ShopStatusService shopStatus = mock(ShopStatusService.class);
        when(shopStatus.getStatus()).thenReturn(StatusConstant.SHOP_OPEN);
        when(orderService.quoteOrder(org.mockito.ArgumentMatchers.any())).thenReturn(
                new OrderQuoteVO(new com.ease2k.life.takeout.vo.OrderFees(2000, 600, 200, 0, 2800), "confirmed"));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new OrderController(orderService, shopStatus, null)).build();

        mvc.perform(post("/user/order/quote").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"addressBookId\":3,\"deliveryStatus\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(1))
                .andExpect(jsonPath("$.data.fees.total").value(2800));
    }

    /**
     * 清理用户和门店请求上下文，避免影响同一测试进程中的其他用例。
     */
    @AfterEach
    void clearContexts() {
        BaseContext.removeCurrentId();
        MerchantScope.bind(null);
    }
}
