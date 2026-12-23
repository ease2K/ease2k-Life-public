package com.ease2k.life.server;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.cache.CacheInvalidations;
import com.ease2k.life.takeout.cache.CacheProtection;
import com.ease2k.life.takeout.cache.LocalMenuCache;
import com.ease2k.life.takeout.config.RedisConfiguration;
import com.ease2k.life.takeout.constant.PaginationMessageConstant;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.controller.admin.NotificationController;
import com.ease2k.life.takeout.entity.Category;
import com.ease2k.life.takeout.exception.PaginationException;
import com.ease2k.life.takeout.handler.GlobalExceptionHandler;
import com.ease2k.life.takeout.handler.PaginationExceptionHandler;
import com.ease2k.life.common.exception.BusinessException;
import com.ease2k.life.common.page.PageData;
import com.ease2k.life.takeout.mapper.NotificationMapper;
import com.ease2k.life.takeout.result.PageResult;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.user.constant.EmailMessageConstant;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.user.exception.EmailException;
import com.ease2k.life.review.utils.SystemConstants;
import com.ease2k.life.user.utils.UserHolder;
import com.ease2k.life.takeout.service.CategoryCache;
import com.ease2k.life.takeout.service.impl.NotificationServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 同一 JVM 使用公共能力时，两个端的异常、响应和身份必须相互独立。
 */
class CommonCompatibilityTest {
    /**
     * 用真实分页序列化器读取旧 JSON，模拟缓存命中并验证行类型和亚秒精度。
     */
    @Test
    void cachedCategoryPage() {
        var manager = new RedisConfiguration().cacheManager(mock(RedisConnectionFactory.class),
                JsonMapper.builder().build(), mock(CacheProtection.class), mock(CacheInvalidations.class),
                mock(LocalMenuCache.class));
        manager.afterPropertiesSet();
        var codec = manager.getCacheConfigurations().get(CategoryCache.ADMIN_PAGE).getValueSerializationPair();
        var old = """
                {"total":9,"records":[{"id":7,"createTime":"2026-12-20T11:12:13.123456"}]}
                """;
        var page = assertInstanceOf(PageResult.class, codec.read(ByteBuffer.wrap(old.getBytes(StandardCharsets.UTF_8))));
        assertEquals(9, page.getTotal());
        var row = assertInstanceOf(Category.class, page.getRecords().getFirst());
        assertEquals(7L, row.getId());
        assertEquals(LocalDateTime.of(2026, 12, 20, 11, 12, 13, 123456000), row.getCreateTime());
        var copy = assertInstanceOf(PageResult.class, codec.read(codec.write(page)));
        assertEquals(page, copy);
    }

    /**
     * 模拟旧缓存 JSON，验证类型化恢复及两种不同的分页响应位置。
     */
    @Test
    void pageFormats() {
        var json = JsonMapper.builder().build();
        var type = json.getTypeFactory().constructParametricType(PageData.class, UserDTO.class);
        String oldPage = "{\"total\":8,\"records\":[{\"id\":23}]}";
        PageData<UserDTO> page = json.readValue(oldPage, type);
        assertEquals(23L, page.records().getFirst().getId());
        var review = json.valueToTree(com.ease2k.life.review.dto.Result.fromPage(page));
        var takeout = json.valueToTree(Result.success(PageResult.from(page)));
        assertTrue(review.path("success").asBoolean());
        assertEquals(8, review.path("total").asInt());
        assertEquals(23, review.at("/data/0/id").asInt());
        assertEquals(1, takeout.path("code").asInt());
        assertEquals(8, takeout.at("/data/total").asInt());
        assertEquals(23, takeout.at("/data/records/0/id").asInt());
        assertFalse(takeout.has("total"));
        assertFalse(review.has("code"));
        assertEquals("LIMIT 0, 10", SystemConstants.pageLimit(-1, 10));
    }

    /**
     * 通知页越界应在访问数据库前返回原有业务错误。
     * @throws Exception 模拟请求执行失败
     */
    @Test
    void invalidNotificationPage() throws Exception {
        var mapper = mock(NotificationMapper.class);
        var service = new NotificationServiceImpl(mapper);
        var mvc = MockMvcBuilders.standaloneSetup(new NotificationController(service))
                .setControllerAdvice(new GlobalExceptionHandler(), new PaginationExceptionHandler()).build();
        mvc.perform(get("/admin/messages/page").param("pageSize", "101"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value("页码必须大于 0，每页条数必须为 1 至 100"))
                .andExpect(jsonPath("$.success").doesNotExist())
                .andExpect(result -> assertInstanceOf(PaginationException.class, result.getResolvedException()));
        verifyNoInteractions(mapper);
    }

    /**
     * 公共基类保留异常链，两个业务模块仍只能捕获各自的业务异常。
     */
    @Test
    void separateExceptions() {
        var cause = new IllegalStateException();
        BusinessException review = new EmailException(EmailMessageConstant.MAIL_SEND_FAILED, cause);
        BusinessException takeout = new PaginationException(PaginationMessageConstant.ORDER_INVALID);
        assertSame(cause, review.getCause());
        assertFalse(review instanceof com.ease2k.life.takeout.exception.BaseException);
        assertFalse(takeout instanceof com.ease2k.life.common.review.exception.BaseException);
    }

    /**
     * 同线程切换门店并模拟异常，验证用户、顾客、商户三个上下文不会相互覆盖。
     */
    @Test
    void independentIdentities() {
        var user = new UserDTO();
        user.setId(9L);
        try {
            UserHolder.saveUser(user);
            BaseContext.setCurrentId(17L);
            MerchantScope.bind(2L);
            assertThrows(IllegalStateException.class, () -> MerchantScope.within(25, () -> {
                assertEquals("25:dish", MerchantScope.key("dish"));
                assertSame(user, UserHolder.getUser());
                assertEquals(17L, BaseContext.getCurrentId());
                throw new IllegalStateException();
            }));
            assertEquals(2L, MerchantScope.current());
        } finally {
            MerchantScope.bind(null);
            BaseContext.removeCurrentId();
            UserHolder.removeUser();
        }
        assertNull(MerchantScope.current());
        assertNull(BaseContext.getCurrentId());
        assertNull(UserHolder.getUser());
    }
}
