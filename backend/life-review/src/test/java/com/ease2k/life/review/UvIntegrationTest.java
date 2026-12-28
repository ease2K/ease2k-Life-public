package com.ease2k.life.review;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static com.ease2k.life.merchant.constant.ShopMessageConstant.SHOP_NOT_FOUND;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/**
 * 在独立初始化库和空 Redis 中验证访客接口的匿名访问与商铺校验
 */
@Tag("review-db")
@EnabledIfSystemProperty(named = "sale.test.port", matches = "[0-9]+")
@Tag("redis")
@EnabledIfSystemProperty(named = "cache.test.port", matches = "[0-9]+")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:${sale.test.port}/review_sale_test?serverTimezone=UTC",
        "spring.datasource.username=root", "spring.datasource.password=",
        "spring.data.redis.host=127.0.0.1", "spring.data.redis.port=${cache.test.port}", "spring.data.redis.password=",
        "review.seckill.consumer=false", "review.email-hmac-secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "logging.level.com.ease2k.life.review=INFO"
})
class UvIntegrationTest {
    @Autowired MockMvc mvc;

    /**
     * 通过真实拦截器和商铺服务验证游客刷新不重复计数，无效商铺拒绝上报
     * @throws Exception 模拟请求失败
     */
    @Test
    void anonymousVisits() throws Exception {
        String visitor = "12345678-1234-4123-8123-123456789abc";
        for (String path : new String[]{"/uv", "/uv/shop/1"}) {
            mvc.perform(post(path).header("X-Visitor-Id", visitor)).andExpect(jsonPath("$.data").value(1));
            mvc.perform(post(path).header("X-Visitor-Id", visitor)).andExpect(jsonPath("$.data").value(1));
            mvc.perform(get(path)).andExpect(jsonPath("$.data").value(1));
        }
        mvc.perform(post("/uv/shop/99999999").header("X-Visitor-Id", visitor))
                .andExpect(jsonPath("$.errorMsg").value(SHOP_NOT_FOUND));
    }
}
