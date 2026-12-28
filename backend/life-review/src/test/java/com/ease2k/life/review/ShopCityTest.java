package com.ease2k.life.review;

import com.baomidou.mybatisplus.extension.conditions.query.QueryChainWrapper;
import com.ease2k.life.review.controller.ShopController;
import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.mapper.ShopMapper;
import com.ease2k.life.merchant.service.ShopService;
import com.ease2k.life.review.service.TakeoutService;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * 验证普通商铺分页的城市条件
 */
class ShopCityTest {
    private final ShopController controller = new ShopController();
    private final TakeoutService takeout = mock(TakeoutService.class);
    private final ShopMapper mapper = mock(ShopMapper.class);
    private final QueryChainWrapper<Shop> query = new QueryChainWrapper<>(mapper);

    /**
     * 保留真实查询条件构建过程，仅替代分页执行
     */
    ShopCityTest() {
        controller.shopService = mock(ShopService.class);
        ReflectionTestUtils.setField(controller, "takeoutService", takeout);
        when(controller.shopService.query()).thenReturn(query);
        when(mapper.selectList(any())).thenReturn(java.util.List.of());
    }

    /**
     * 带市后缀和空格的输入应与商户保存的城市名匹配。
     */
    @Test
    void searchByCityAndName() {
        controller.queryShopByName("茶", " 武汉市 ", 1);
        assertThat(query.getWrapper().getSqlSegment()).contains("city =", "name LIKE", "LIMIT 0, 10");
        assertThat(query.getWrapper().getParamNameValuePairs()).containsValues("武汉", "%茶%");
        // 关键词搜索按 ID 排序，无需跨库核验推荐店的外卖开通状态。
        verifyNoInteractions(takeout);
    }

    /**
     * 城市条件不能覆盖原有的分类条件。
     */
    @Test
    void filterByCityAndType() {
        controller.queryShopByType(3, "上海", 1, null, null, 5000);
        assertThat(query.getWrapper().getSqlSegment()).contains("city =", "type_id =", "LIMIT 0, 5");
        assertThat(query.getWrapper().getParamNameValuePairs()).containsValues("上海", 3);
    }

    /**
     * 清空选择后，未标注城市的商户也应参与查询。
     */
    @Test
    void ignoreBlankCity() {
        when(takeout.featuredShopId()).thenReturn(25L);
        controller.queryShopByName("  ", " ", 1);
        verify(controller.shopService).recommended(25L, null, new com.ease2k.life.common.page.PageRequest(1, 10));
        verify(controller.shopService, never()).query();
        verify(takeout).featuredShopId();
    }
}
