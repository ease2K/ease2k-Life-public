package com.ease2k.life.takeout;

import com.ease2k.life.takeout.constant.JwtClaimsConstant;
import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.controller.user.AddressBookController;
import com.ease2k.life.takeout.handler.GlobalExceptionHandler;
import com.ease2k.life.takeout.interceptor.JwtTokenUserInterceptor;
import com.ease2k.life.takeout.properties.JwtProperties;
import com.ease2k.life.takeout.service.AddressBookService;
import com.ease2k.life.takeout.utils.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(MockitoExtension.class)
class RequestBoundaryTest {
    private static final String KEY = "local-request-boundary-test-only";
    private static final String PATH = "/user/addressBook";
    @Mock private AddressBookService addresses;
    private MockMvc mvc;

    /**
     * 通过真实的拦截器和异常处理器验证请求边界。
     */
    @BeforeEach
    void setup() {
        JwtProperties properties = new JwtProperties();
        properties.setUserSecretKey(KEY);
        properties.setUserTokenName("token");
        // 与运行时使用相同的构造器注入依赖。
        JwtTokenUserInterceptor interceptor = new JwtTokenUserInterceptor(properties);
        AddressBookController controller = new AddressBookController(addresses);
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(interceptor).build();
    }

    /**
     * 使用不可变声明签发请求令牌。
     * @param claims 请求身份声明
     * @return 测试令牌
     */
    private String token(Map<String, Object> claims) {
        return JwtUtil.createJWT(KEY, 60000, claims);
    }

    /**
     * 缺少用户 ID 或格式错误时不能进入业务层。
     */
    @Test
    void rejectsInvalidIdentities() throws Exception {
        mvc.perform(put(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(put(PATH).header("token", token(Map.of())))
                .andExpect(status().isUnauthorized());
        for (String value : new String[]{"abc", "0", "-1"}) {
            String token = token(Map.of(JwtClaimsConstant.USER_ID, value));
            mvc.perform(put(PATH).header("token", token)).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(addresses);
        assertThat(BaseContext.getCurrentId()).isNull();
    }

    /**
     * 旧客户端多传归属和默认标识时仍可修改普通字段。
     */
    @Test
    void bindsPartialUpdateAndClearsContext() throws Exception {
        String token = token(Map.of(JwtClaimsConstant.USER_ID, 7));
        mvc.perform(put(PATH).header("token", token).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"id":3,"label":"","userId":999,"isDefault":1}
                        """)).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(1));
        verify(addresses).update(argThat(dto -> dto.getId() == 3L && "".equals(dto.getLabel())));
        assertThat(BaseContext.getCurrentId()).isNull();
    }

    /**
     * 重复键异常只返回业务提示，不返回数据库错误原文。
     */
    @Test
    void hidesDuplicateValue() throws Exception {
        String token = token(Map.of(JwtClaimsConstant.USER_ID, 7));
        doThrow(new DuplicateKeyException("duplicate private value")).when(addresses).update(any());
        mvc.perform(put(PATH).header("token", token).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"id":3,"label":"家"}
                        """)).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value(MessageConstant.DATA_ALREADY_EXISTS));
        assertThat(BaseContext.getCurrentId()).isNull();
    }

    /**
     * 模拟服务层意外故障，确认响应不泄露异常原文。
     * @throws Exception 模拟请求失败
     */
    @Test
    void hidesUnexpectedFailures() throws Exception {
        doThrow(new IllegalStateException("private value")).when(addresses).list(any());
        var result = mvc.perform(get(PATH + "/list").header("token", token(Map.of(JwtClaimsConstant.USER_ID, 7))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.msg").value(MessageConstant.UNKNOWN_ERROR)).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("private value");
    }

    /**
     * 验证请求解析、路由、权限和上传限制不会被兜底转换为成功状态。
     * @throws Exception 模拟请求失败
     */
    @Test
    void preservesClientErrors() throws Exception {
        String token = token(Map.of(JwtClaimsConstant.USER_ID, 7));
        mvc.perform(put(PATH).header("token", token).contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest());
        mvc.perform(get(PATH + "/invalid").header("token", token)).andExpect(status().isBadRequest());
        mvc.perform(patch(PATH).header("token", token)).andExpect(status().isMethodNotAllowed());

        doThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED))
                .doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN))
                .doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND))
                .doThrow(new MaxUploadSizeExceededException(1)).when(addresses).list(any());
        for (int code : new int[]{401, 403, 404, 413}) {
            mvc.perform(get(PATH + "/list").header("token", token)).andExpect(status().is(code));
        }
    }
}
