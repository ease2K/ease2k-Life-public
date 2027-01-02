package com.ease2k.life.review;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.ease2k.life.review.config.MvcConfig;
import com.ease2k.life.review.controller.UserController;
import com.ease2k.life.user.dto.LoginFormDTO;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.user.entity.User;
import com.ease2k.life.user.exception.EmailException;
import com.ease2k.life.user.exception.LoginException;
import com.ease2k.life.user.exception.PasswordException;
import com.ease2k.life.user.exception.UserException;
import com.ease2k.life.user.exception.VerificationCodeException;
import com.ease2k.life.review.handler.GlobalExceptionHandler;
import com.ease2k.life.user.mapper.UserMapper;
import com.ease2k.life.user.service.UserInfoService;
import com.ease2k.life.review.service.ProfileService;
import com.ease2k.life.review.service.UserService;
import com.ease2k.life.user.service.PlatformSessionService;
import com.ease2k.life.user.service.impl.AuthService;
import com.ease2k.life.review.service.impl.UserServiceImpl;
import com.ease2k.life.user.utils.EmailHmacUtils;
import com.ease2k.life.user.utils.UserHolder;
import jakarta.mail.Multipart;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.time.Duration;
import java.util.Base64;
import java.util.List;

import static com.ease2k.life.review.utils.RedisConstants.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitWebConfig
@TestPropertySource(properties = {
        "review.mail.from=test@example.com",
        "review.mail.reply-to=reply@example.com"
})
class LoginTest {

    /**
     * 用连续字节构造可复现的测试向量，使邮箱摘要断言不依赖本机密钥。
     *
     * @param registry 当前测试上下文的配置项
     */
    @DynamicPropertySource
    static void registerTestKey(DynamicPropertyRegistry registry) {
        byte[] vector = new byte[32];
        for (int i = 0; i < vector.length; i++) {
            vector[i] = (byte) i;
        }
        registry.add("review.email-hmac-secret", () -> Base64.getEncoder().encodeToString(vector));
    }

    // 使用真实 MVC 配置和登录服务，隔离数据库、邮件和 Redis。
    @Configuration
    @EnableWebMvc
    @ComponentScan(basePackageClasses = GlobalExceptionHandler.class)
    @Import({MvcConfig.class, UserController.class, ProfileService.class, UserServiceImpl.class, AuthService.class,
            PlatformSessionService.class, EmailHmacUtils.class})
    static class Config {}

    @MockitoBean UserMapper mapper;
    @MockitoBean UserInfoService infoService;
    @MockitoBean StringRedisTemplate redis;
    @MockitoBean JavaMailSender mail;
    @Autowired PlatformSessionService sessions;
    @Autowired EmailHmacUtils emailHmac;
    @Autowired UserService service;
    @Autowired WebApplicationContext context;

    private static final String EMAIL = "test@example.com";
    // 用字节 0 至 31 作为测试密钥，预期摘要由独立实现计算。
    private static final String EMAIL_DIGEST = "8f94f6d24b7cbb124d81bc99b47d1f3af994893cbf7a6a7e843661a784b1903b";
    private ValueOperations<String, String> values;
    private MockMvc mvc;
    private LoginFormDTO form;

    /**
     * 准备包含大小写、前导零和首尾空格的登录请求
     */
    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        values = mock();
        when(redis.opsForValue()).thenReturn(values);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), anyList())).thenReturn(1L);
        form = new LoginFormDTO();
        form.setEmail(" Test@Example.com ");
        form.setCode("012345");
    }

    /**
     * 固定密钥和邮箱须命中旧验证码及限流键。
     */
    @Test
    void legacyEmailDigest() {
        assertThat(emailHmac.digest(EMAIL)).isEqualTo(EMAIL_DIGEST);
    }

    /**
     * 启动时拒绝格式错误或长度不足的密钥
     */
    @Test
    void rejectInvalidHmacSecret() {
        for (String secret : List.of("", "invalid!", "AQID")) {
            assertThatThrownBy(() -> new EmailHmacUtils(secret)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    /**
     * 模拟发送验证码，核对 Life 邮件文案、缓存一致性和发送限频。
     * @throws Exception 模拟请求或解析邮件失败
     */
    @Test
    void sendCode() throws Exception {
        MimeMessage message = new JavaMailSenderImpl().createMimeMessage();
        when(mail.createMimeMessage()).thenReturn(message);
        when(values.setIfAbsent(EMAIL_CODE_LIMIT_KEY + EMAIL_DIGEST, "1", Duration.ofSeconds(60)))
                .thenReturn(true, false);
        mvc.perform(post("/user/code").param("email", form.getEmail()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        assertThatThrownBy(() -> service.sendCode(EMAIL)).isInstanceOf(VerificationCodeException.class)
                .hasMessage("验证码发送过于频繁，请稍后再试");
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(values).set(eq(EMAIL_CODE_KEY + EMAIL_DIGEST), code.capture(), eq(Duration.ofMinutes(5)));
        assertThat(code.getValue()).matches("[0-9]{6}");
        verify(mail).send(message);
        message.saveChanges();
        assertThat(message.getSubject()).isEqualTo("【ease2k-Life】您的邮箱验证码");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo(EMAIL);
        assertThat(message.getReplyTo()[0].toString()).isEqualTo("reply@example.com");

        // 两种邮件正文都应展示相同验证码和 5 分钟有效期。
        Multipart root = (Multipart) message.getContent();
        assertThat(root.getBodyPart(0).isMimeType("multipart/alternative")).isTrue();
        Multipart bodies = (Multipart) root.getBodyPart(0).getContent();
        assertThat(bodies.getBodyPart(0).isMimeType("text/plain")).isTrue();
        assertThat(bodies.getBodyPart(1).isMimeType("text/html")).isTrue();
        for (int i = 0; i < bodies.getCount(); i++) {
            assertThat((String) bodies.getBodyPart(i).getContent())
                    .contains("请在 ease2k-Life", "ease2k-Life 团队", code.getValue(), "5 分钟")
                    .doesNotContain("{{", "Review");
        }
    }

    /**
     * 模拟固定窗口边界，超限请求不触发查库或发信。
     * @throws Exception 模拟请求失败
     */
    @Test
    void limits() throws Exception {
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(),
                eq(List.of("login:email:ip-limit:127.0.0.1")))).thenReturn(16L);
        mvc.perform(post("/user/code").param("email", EMAIL)).andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResolvedException()).isInstanceOf(VerificationCodeException.class));
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(),
                eq(List.of("login:pwd:ip-limit:127.0.0.1")))).thenReturn(61L, 60L);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(),
                eq(List.of("login:pwd:account-limit:" + EMAIL_DIGEST)))).thenReturn(9L, 8L);
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/user/login").contentType("application/json")
                            .content("{\"email\":\"Test@example.com\",\"password\":\"Test-123\"}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.errorMsg").value("操作过于频繁，请稍后再试"));
        }
        verifyNoInteractions(mapper, mail);
        form.setCode(null);
        form.setPassword("Test-123");
        assertThatThrownBy(() -> service.login(form, "127.0.0.1")).isInstanceOf(PasswordException.class);
    }

    /**
     * 核对实际更新语句，模拟改密后主库版本变化，旧令牌不得恢复或续期。
     * @throws Exception 映射方法不存在
     */
    @Test
    void resetInvalidatesSession() throws Exception {
        var sql = UserMapper.class.getMethod("updatePassword", String.class, String.class)
                .getAnnotation(org.apache.ibatis.annotations.Update.class).value();
        assertThat(String.join(" ", sql)).contains("review_revision = review_revision + 1");
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), anyList(), eq("012345"))).thenReturn(1L);
        when(mapper.updatePassword(eq(EMAIL), anyString())).thenReturn(1);
        when(mapper.idByEmail(EMAIL)).thenReturn(7L);
        form.setPassword("Test-123");
        assertThat(service.setPassword(form).getSuccess()).isTrue();
        verify(mapper).updatePassword(eq(EMAIL), anyString());
        verify(redis).delete("login:user:rev:7");
        when(values.get(LOGIN_USER_KEY + "old")).thenReturn("{\"id\":7,\"reviewRevision\":1}");
        when(mapper.activeRevision(7L)).thenReturn(2L);
        UserHolder.removeUser();
        sessions.restore("old");
        verify(mapper).activeRevision(7L);
        verify(redis, never()).expire(anyString(), any(Duration.class));
        assertThat(UserHolder.getUser()).isNull();
    }

    /**
     * 发信失败时释放限频，允许用户立即重试
     */
    @Test
    void releaseLimitOnMailFailure() throws Exception {
        String limitKey = EMAIL_CODE_LIMIT_KEY + EMAIL_DIGEST;
        when(values.setIfAbsent(limitKey, "1", EMAIL_CODE_LIMIT_TTL)).thenReturn(true);
        when(mail.createMimeMessage()).thenReturn(new JavaMailSenderImpl().createMimeMessage());
        doThrow(new MailSendException("SMTP")).when(mail).send(any(MimeMessage.class));
        mvc.perform(post("/user/code").param("email", EMAIL))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("验证码邮件发送失败，请稍后重试"));
        verify(redis).delete(limitKey);
        verify(redis).execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of("login:email:ip-limit:127.0.0.1")));
        verify(redis, never()).delete(startsWith("login:email:ip-limit:"));
        verify(values, never()).set(anyString(), anyString(), any(Duration.class));
    }

    /**
     * 邮箱格式错误时不调用邮件或缓存服务
     */
    @Test
    void rejectInvalidEmail() {
        assertThatThrownBy(() -> service.sendCode("invalid")).isInstanceOf(EmailException.class)
                .hasMessage("邮箱格式不正确");
        verifyNoInteractions(mail, redis);
    }

    /**
     * 无效或已过期的验证码不能触发注册
     */
    @Test
    void rejectInvalidCode() {
        form.setCode("12345a");
        assertThatThrownBy(() -> service.login(form)).isInstanceOf(VerificationCodeException.class)
                .hasMessage("验证码错误或已过期");
        verifyNoInteractions(redis);
        form.setCode("012345");
        assertThatThrownBy(() -> service.login(form)).isInstanceOf(VerificationCodeException.class)
                .hasMessage("验证码错误或已过期");
        verifyNoInteractions(mapper);
    }

    /**
     * 同一验证码仅首次成功，保存用户后才生成登录状态
     */
    @Test
    void registerOnce() {
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(EMAIL_CODE_KEY + EMAIL_DIGEST)), eq("012345")))
                .thenReturn(1L, 0L);
        when(mapper.insert(any(User.class))).thenAnswer(call -> {
            User user = call.getArgument(0);
            assertThat(user.getEmail()).isEqualTo(EMAIL);
            assertThat(user.getNickName()).startsWith("user_");
            user.setId(7L);
            return 1;
        });
        Result result = service.login(form);
        assertThat(result.getSuccess()).isTrue();
        verify(values).set(eq(LOGIN_USER_KEY + result.getData()), contains("\"id\":7"),
                eq(Duration.ofHours(24)));
        assertThatThrownBy(() -> service.login(form)).isInstanceOf(VerificationCodeException.class)
                .hasMessage("验证码错误或已过期");
        verify(mapper).insert(any(User.class));
    }

    /**
     * 已有邮箱直接登录，保留原账号和昵称
     */
    @Test
    void existingEmail() throws Exception {
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), anyList(), eq("012345"))).thenReturn(1L);
        when(mapper.selectOne(ArgumentMatchers.<Wrapper<User>>any(), eq(true)))
                .thenReturn(new User().setId(10L).setNickName("原昵称"));
        mvc.perform(post("/user/login").contentType("application/json")
                        .content("""
                                {"email":"test@example.com","code":"012345"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").isString());
        verify(mapper, never()).insert(any(User.class));
        verify(values).set(anyString(), contains("原昵称"), eq(Duration.ofHours(24)));
    }

    /**
     * 同一邮箱并发创建发生唯一键冲突时复用已注册用户
     */
    @Test
    void concurrentRegistration() {
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), anyList(), eq("012345"))).thenReturn(1L);
        when(mapper.selectOne(ArgumentMatchers.<Wrapper<User>>any(), eq(true))).thenReturn(null).thenReturn(new User().setId(8L));
        when(mapper.insert(any(User.class))).thenThrow(new DuplicateKeyException("email"));
        assertThat(service.login(form).getSuccess()).isTrue();
        verify(values).set(anyString(), contains("\"id\":8"), eq(Duration.ofHours(24)));
    }

    /**
     * 通过接口设置密码，重置后仅新密码可用，令牌中不包含密码摘要
     */
    @Test
    void passwordLifecycle() throws Exception {
        User account = new User().setId(20L);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(EMAIL_CODE_KEY + EMAIL_DIGEST)),
                eq("012345"))).thenReturn(1L, 0L);
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(EMAIL_CODE_KEY + EMAIL_DIGEST)),
                eq("123456"))).thenReturn(1L);
        when(mapper.updatePassword(eq(EMAIL), anyString())).thenAnswer(call -> {
            account.setPassword(call.getArgument(1));
            return 1;
        });
        when(mapper.selectOne(ArgumentMatchers.<Wrapper<User>>any(), eq(true))).thenReturn(account);
        mvc.perform(post("/user/password").contentType("application/json")
                        .content("""
                                {"email":"Test@Example.com","code":"012345","password":"First-123"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        assertThat(account.getPassword()).startsWith("$2a$10$");
        form.setPassword("Second-123");
        assertThatThrownBy(() -> service.setPassword(form)).isInstanceOf(VerificationCodeException.class)
                .hasMessage("验证码错误或已过期");
        form.setCode("123456");
        assertThat(service.setPassword(form).getSuccess()).isTrue();
        form.setCode(null);
        form.setPassword("First-123");
        assertThatThrownBy(() -> service.login(form)).isInstanceOf(PasswordException.class)
                .hasMessage("邮箱或密码不正确");
        mvc.perform(post("/user/login").contentType("application/json")
                        .content("""
                                {"email":"Test@Example.com","password":"Second-123"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").isString());
        verify(values).set(startsWith(LOGIN_USER_KEY), argThat((String json) -> !json.contains("password") && !json.contains("$2")), eq(Duration.ofHours(24)));
        verify(mapper, never()).insert(any(User.class));
    }

    /**
     * 未注册或未设置密码均无法密码登录，设置密码也不会新建账号
     */
    @Test
    void passwordDoesNotRegister() {
        form.setCode(null);
        form.setPassword("Test-123");
        when(mapper.selectOne(ArgumentMatchers.<Wrapper<User>>any(), eq(true)))
                .thenReturn(null).thenReturn(new User().setId(10L));
        assertThatThrownBy(() -> service.login(form)).isInstanceOf(PasswordException.class)
                .hasMessage("邮箱或密码不正确");
        assertThatThrownBy(() -> service.login(form)).isInstanceOf(PasswordException.class)
                .hasMessage("邮箱或密码不正确");
        form.setCode("012345");
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), anyList(), eq("012345"))).thenReturn(1L);
        assertThatThrownBy(() -> service.setPassword(form)).isInstanceOf(UserException.class)
                .hasMessage("请先使用邮箱验证码登录注册");
        verify(mapper, never()).insert(any(User.class));
        verifyNoInteractions(values);
    }

    /**
     * 两种登录凭据不能混用，密码长度不合法时保留验证码
     */
    @Test
    void rejectInvalidPasswordForm() {
        form.setPassword("Test-123");
        assertThatThrownBy(() -> service.login(form)).isInstanceOf(LoginException.class)
                .hasMessage("请填写邮箱并选择验证码或密码登录");
        form.setPassword("short");
        assertThatThrownBy(() -> service.setPassword(form)).isInstanceOf(PasswordException.class)
                .hasMessage("密码至少 8 个字符且不超过 72 字节，须包含大写字母、小写字母、数字和特殊符号");
        form.setPassword("密".repeat(25));
        assertThatThrownBy(() -> service.setPassword(form)).isInstanceOf(PasswordException.class)
                .hasMessage("密码至少 8 个字符且不超过 72 字节，须包含大写字母、小写字母、数字和特殊符号");
        verifyNoInteractions(mapper, redis);
    }

    /**
     * 任一类别缺失、仅有空格或超过字节上限时不消耗验证码
     */
    @Test
    void rejectWeakPasswordsBeforeCode() {
        for (String password : List.of("abc123!@", "ABC123!@", "Abcdef!@", "Abcd1234",
                "Abcd123 ", "Abcd123中", "Abc12!@", "Aa1!" + "密".repeat(23))) {
            form.setPassword(password);
            assertThatThrownBy(() -> service.setPassword(form)).isInstanceOf(PasswordException.class)
                    .hasMessage("密码至少 8 个字符且不超过 72 字节，须包含大写字母、小写字母、数字和特殊符号");
        }
        verifyNoInteractions(redis, mapper);
    }

    /**
     * 四类齐全且刚好达到长度边界时允许设置
     */
    @Test
    void acceptPasswordBoundaries() {
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), anyList(), eq("012345"))).thenReturn(1L);
        when(mapper.updatePassword(eq(EMAIL), anyString())).thenReturn(1);
        for (String password : List.of("Abc123!@", "Aa1！" + "密".repeat(22))) {
            form.setPassword(password);
            assertThat(service.setPassword(form).getSuccess()).isTrue();
        }
    }

    /**
     * 新规则不阻止已设置旧密码的用户登录
     */
    @Test
    void legacyPasswordLogin() {
        // 旧版 Spring 编码器生成的固定测试向量，避免新实现自证兼容。
        String hash = "$2a$10$Kd2gG9m/Sk5vDxq6ABIlB.tpQrKmLtZoSRDFWrM0FAmRupuyjyk.O";
        User account = new User().setId(21L);
        when(mapper.selectOne(ArgumentMatchers.<Wrapper<User>>any(), eq(true))).thenReturn(account);
        form.setCode(null);
        form.setPassword("old-password");
        for (String prefix : List.of("$2a$", "$2b$", "$2y$")) {
            account.setPassword(prefix + hash.substring(4));
            assertThat(service.login(form).getSuccess()).isTrue();
        }
        account.setPassword("$2x$" + hash.substring(4));
        assertThatThrownBy(() -> service.login(form)).isInstanceOf(PasswordException.class);
        account.setPassword(hash);
        form.setPassword("Aa1！" + "密".repeat(22) + "x");
        assertThatThrownBy(() -> service.login(form)).isInstanceOf(PasswordException.class);
        assertThatThrownBy(() -> service.setPassword(form)).isInstanceOf(PasswordException.class);
    }

    /**
     * 各类业务异常优先匹配自己的处理器，保留接口提示
     */
    @Test
    void businessErrorResponses() throws Exception {
        mvc.perform(post("/user/code").param("email", "invalid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("邮箱格式不正确"));
        mvc.perform(post("/user/login").contentType("application/json")
                        .content("""
                                {"email":"test@example.com","password":"short"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("邮箱或密码不正确"));
        mvc.perform(post("/user/login").contentType("application/json")
                        .content("""
                                {"email":"test@example.com","code":"invalid"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("验证码错误或已过期"));

        // 验证码正确但账号不存在时，仍提示先注册。
        when(redis.execute(ArgumentMatchers.<RedisScript<Long>>any(), anyList(), eq("012345"))).thenReturn(1L);
        mvc.perform(post("/user/password").contentType("application/json")
                        .content("""
                                {"email":"test@example.com","code":"012345","password":"Test-123"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("请先使用邮箱验证码登录注册"));
    }

    /**
     * 非业务异常只返回系统提示，避免暴露底层错误
     */
    @Test
    void systemErrorResponse() throws Exception {
        when(mapper.selectOne(ArgumentMatchers.<Wrapper<User>>any(), eq(true)))
                .thenThrow(new IllegalStateException("模拟查询失败"));
        mvc.perform(post("/user/login").contentType("application/json")
                        .content("""
                                {"email":"test@example.com","password":"Test-123"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("服务器异常"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    /**
     * 旧客户端仅提交手机号和密码时，不查询账号或生成令牌
     */
    @Test
    void rejectPhoneLogin() throws Exception {
        mvc.perform(post("/user/login").contentType("application/json")
                        .content("""
                                {"phone":"13800000000","password":"demo"}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorMsg").value("请填写邮箱并选择验证码或密码登录"))
                .andExpect(jsonPath("$.data").doesNotExist());
        verifyNoInteractions(mapper, redis);
    }

    /**
     * 匿名访问可进入登录接口，无法获取当前用户
     */
    @Test
    void anonymousRequests() throws Exception {
        mvc.perform(post("/user/login").contentType("application/json").content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(false));
        mvc.perform(post("/user/profile").param("nickName", "访客")).andExpect(status().isUnauthorized());
        mvc.perform(get("/user/me")).andExpect(status().isUnauthorized());
        mvc.perform(post("/user/logout").header("authorization", "expired"))
                .andExpect(status().isUnauthorized());
    }

    /**
     * 验证续期、线程清理及退出时的令牌范围
     */
    @Test
    void sessionLifecycle() throws Exception {
        String key = LOGIN_USER_KEY + "demo";
        when(values.get(key)).thenReturn("{\"id\":7}");
        when(redis.expire(key, Duration.ofHours(24))).thenReturn(true);
        // 会话只恢复身份，昵称从数据库读取。
        when(mapper.selectById(7L)).thenReturn(new User().setId(7L).setNickName("新昵称"));
        mvc.perform(get("/user/me").header("authorization", "demo"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(7))
                .andExpect(jsonPath("$.data.nickName").value("新昵称"));
        verify(redis).expire(key, Duration.ofHours(24));
        assertThat(UserHolder.getUser()).isNull();
        mvc.perform(post("/user/logout").header("authorization", "demo"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        verify(redis).delete(key);
    }
}
