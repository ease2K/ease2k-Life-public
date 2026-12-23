package com.ease2k.life.server;

import com.ease2k.life.review.controller.BlogCommentsController;
import com.ease2k.life.user.dto.LoginFormDTO;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.review.entity.Blog;
import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.marketing.entity.Voucher;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * 点评使用 ISO 时间并省略空字段，外卖仍使用商家端约定的时间格式。
 */
@Configuration(proxyBeanMethods = false)
public class ReviewJsonConfig implements WebMvcConfigurer {
    /**
     * 只为点评请求体和统一响应绑定专用序列化配置，不修改外卖缓存和 WebSocket。
     * @param builder 服务端消息转换器配置
     */
    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        var review = JsonMapper.builder()
                .changeDefaultPropertyInclusion(value -> value.withValueInclusion(JsonInclude.Include.NON_NULL))
                .build();
        builder.configureMessageConverters(converter -> {
            if (converter instanceof JacksonJsonHttpMessageConverter json) {
                for (var type : List.of(Result.class, Blog.class, Shop.class, Voucher.class,
                        LoginFormDTO.class, BlogCommentsController.Input.class)) {
                    json.registerMappersForType(type, formats -> {
                        formats.put(MediaType.APPLICATION_JSON, review);
                        formats.put(MediaType.parseMediaType("application/*+json"), review);
                    });
                }
            }
        });
    }
}
