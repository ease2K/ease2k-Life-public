package com.ease2k.life.user.service.impl;

import org.springframework.util.StringUtils;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.ease2k.life.user.constant.EmailMessageConstant;
import com.ease2k.life.user.constant.LoginMessageConstant;
import com.ease2k.life.user.constant.PasswordMessageConstant;
import com.ease2k.life.user.constant.UserMessageConstant;
import com.ease2k.life.user.constant.VerificationCodeMessageConstant;
import com.ease2k.life.user.dto.LoginFormDTO;
import com.ease2k.life.user.entity.User;
import com.ease2k.life.user.exception.EmailException;
import com.ease2k.life.user.exception.LoginException;
import com.ease2k.life.user.exception.PasswordException;
import com.ease2k.life.user.exception.UserException;
import com.ease2k.life.user.exception.VerificationCodeException;
import com.ease2k.life.user.mapper.UserMapper;
import com.ease2k.life.user.service.PlatformSessionService;
import com.ease2k.life.user.utils.EmailHmacUtils;
import com.ease2k.life.user.utils.LoginKeys;
import com.ease2k.life.user.utils.RegexUtils;
import jakarta.annotation.Resource;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import at.favre.lib.crypto.bcrypt.BCrypt;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 平台登录、注册与密码管理，响应格式由调用方适配。
 */
@Slf4j
@Service
@Qualifier("reviewTransactionManager")
public class AuthService {
    @Resource
    private UserMapper users;

    @Resource
    private PlatformSessionService sessions;

    // 平台账号沿用旧工作因子与哈希格式，登录兼容三种历史前缀。
    private static final int BCRYPT_COST = 10;
    private static final Pattern PASSWORD_HASH = Pattern.compile("[$]2[aby][$](0[4-9]|[12][0-9]|3[01])[$][./A-Za-z0-9]{53}");
    // 新密码必须包含四类字符，空白和汉字不算特殊符号。
    private static final Pattern PASSWORD_TYPES = Pattern.compile(
            "(?=.*[A-Z])(?=.*[a-z])(?=.*[0-9])(?=.*[\\p{P}\\p{S}]).*", Pattern.DOTALL);
    private static final SecureRandom RANDOM = new SecureRandom();
    // 登录和密码设置共用 Life 账号，邮件主题和两种正文统一使用平台名称。
    private static final String EMAIL_BRAND = "ease2k-Life";
    private static final ClassPathResource CODE_TEMPLATE =
            new ClassPathResource("templates/email/verification-code.html");

    // 仅窗口内首次请求设置过期时间，后续尝试不会延长封锁。
    private static final RedisScript<Long> ATTEMPTS = RedisScript.of("""
            local n = redis.call('INCR', KEYS[1])
            if n == 1 then redis.call('EXPIRE', KEYS[1], 60) end
            return n
            """, Long.class);

    /**
     * 按一分钟固定窗口计数，未取得计数时拒绝请求。
     * @param key 限流维度键
     * @param limit 窗口内允许的请求数
     * @return 是否拒绝
     */
    private boolean exceeded(String key, int limit) {
        Long count = stringRedisTemplate.execute(ATTEMPTS, List.of(key));
        return count == null || count > limit;
    }

    // 比较和删除在 Redis 中一次完成，输错时保留验证码，并发提交时仅一次成功。
    private static final RedisScript<Long> CONSUME_CODE =
            RedisScript.of(new ClassPathResource("lua/login/consume-code.lua"), Long.class);

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private EmailHmacUtils emailHmacUtils;

    @Resource
    private JavaMailSender mailSender;

    // 验证码邮件的发件地址。
    @Value("${review.mail.from:}")
    private String mailFrom;

    // 验证码邮件的回复地址。
    @Value("${review.mail.reply-to:}")
    private String mailReplyTo;

    /**
     * 发送邮箱验证码，同一邮箱每分钟最多发送一次
     * @param email 收件邮箱
     */
    public void sendCode(String email) {
        sendCode(email, null);
    }

    /**
     * 先按来源限制发信请求，再应用单邮箱冷却。
     * @param email 收件邮箱
     * @param remoteIp 容器解析的客户端地址，内部调用可为空
     * @throws VerificationCodeException 发送过于频繁
     */
    public void sendCode(String email, String remoteIp) {
        email = normalizeEmail(email);
        if (RegexUtils.isEmailInvalid(email)) {
            throw new EmailException(EmailMessageConstant.EMAIL_INVALID);
        }
        if (!StringUtils.hasText(mailFrom)) {
            throw new EmailException(EmailMessageConstant.MAIL_NOT_CONFIGURED);
        }

        if (StringUtils.hasText(remoteIp) && exceeded(LoginKeys.CODE_IP + remoteIp, 15)) {
            throw new VerificationCodeException(VerificationCodeMessageConstant.CODE_SEND_TOO_FREQUENT);
        }
        // 限频和验证码复用同一摘要，两个 Redis 键都避免暴露邮箱。
        String emailDigest = emailHmacUtils.digest(email);
        String limitKey = LoginKeys.EMAIL_CODE_LIMIT_KEY + emailDigest;
        Boolean allowed = stringRedisTemplate.opsForValue().setIfAbsent(
                limitKey, "1", LoginKeys.EMAIL_CODE_LIMIT_TTL);
        if (!Boolean.TRUE.equals(allowed)) {
            throw new VerificationCodeException(VerificationCodeMessageConstant.CODE_SEND_TOO_FREQUENT);
        }

        String code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        try {
            mailSender.send(createCodeMessage(email, code));
            stringRedisTemplate.opsForValue().set(
                    LoginKeys.EMAIL_CODE_KEY + emailDigest, code,
                    LoginKeys.EMAIL_CODE_TTL);
        } catch (IOException | MessagingException | RuntimeException e) {
            // 邮件发送或验证码缓存失败时只释放邮箱冷却，保留来源计数。
            stringRedisTemplate.delete(limitKey);
            log.error("发送登录验证码失败，异常类型：{}", e.getClass().getSimpleName());
            throw new EmailException(EmailMessageConstant.MAIL_SEND_FAILED, e);
        }
    }

    /**
     * 同时提供纯文本和 HTML 正文，由邮箱客户端选择显示格式
     * @param email 收件邮箱
     * @param code 邮箱验证码
     * @return 待发送的验证码邮件
     * @throws MessagingException 邮件内容或收发地址设置失败
     * @throws IOException 邮件资源读取失败
     */
    private MimeMessage createCodeMessage(String email, String code) throws MessagingException, IOException {
        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_MIXED,
                StandardCharsets.UTF_8.name());
        helper.setFrom(mailFrom);
        helper.setTo(email);
        if (StringUtils.hasText(mailReplyTo)) {
            helper.setReplyTo(mailReplyTo);
        }
        helper.setSubject("【" + EMAIL_BRAND + "】您的邮箱验证码");

        // 两种邮件正文都按分钟展示验证码的缓存有效期。
        String minutes = Long.toString(LoginKeys.EMAIL_CODE_TTL.toMinutes());
        String html = CODE_TEMPLATE.getContentAsString(StandardCharsets.UTF_8)
                .replace("{{brand}}", EMAIL_BRAND)
                .replace("{{code}}", code)
                .replace("{{minutes}}", minutes);
        String plain = """
                您好！
                请在 %s 的登录或密码设置页面输入以下验证码：

                %s

                验证码在 %s 分钟内有效。请勿将验证码告知任何人，包括平台工作人员。
                如果您没有发起此次操作，请忽略这封邮件。

                %s 团队
                此邮件由系统自动发送，请勿直接回复。
                """.formatted(EMAIL_BRAND, code, minutes, EMAIL_BRAND);
        helper.setText(plain, html);
        return message;
    }

    /**
     * 验证码和密码二选一，仅验证码登录允许注册
     * @param form 邮箱及验证码或密码
     * @return 登录令牌
     */
    public String login(LoginFormDTO form) {
        return login(form, null);
    }

    /**
     * 密码尝试在查库和 BCrypt 校验前按来源与账号分别计数。
     * @param form 邮箱及验证码或密码
     * @param remoteIp 容器解析的客户端地址，内部调用可为空
     * @return 登录令牌
     * @throws LoginException 登录方式无效或尝试过于频繁
     */
    public String login(LoginFormDTO form, String remoteIp) {
        String email = normalizeEmail(form.getEmail());
        if (RegexUtils.isEmailInvalid(email) || (form.getCode() == null) == (form.getPassword() == null)) {
            throw new LoginException(LoginMessageConstant.LOGIN_FORM_INVALID);
        }
        User user;
        if (form.getPassword() != null) {
            if ((StringUtils.hasText(remoteIp) && exceeded(LoginKeys.PASSWORD_IP + remoteIp, 60))
                    || exceeded(LoginKeys.PASSWORD_ACCOUNT + emailHmacUtils.digest(email), 8)) {
                throw new LoginException(LoginMessageConstant.TOO_FREQUENT);
            }
            if (!validPasswordLength(form.getPassword())) {
                throw new PasswordException(PasswordMessageConstant.PASSWORD_ERROR);
            }
            user = users.selectOne(new QueryWrapper<User>().select("id", "nick_name", "icon", "password")
                    .eq("email", email), true);
            if (user == null || !StringUtils.hasText(user.getPassword())
                    || !PASSWORD_HASH.matcher(user.getPassword()).matches()
                    || !BCrypt.verifyer().verify(form.getPassword().toCharArray(), user.getPassword()).verified) {
                throw new PasswordException(PasswordMessageConstant.PASSWORD_ERROR);
            }
        } else {
            if (!consumeCode(email, form.getCode())) {
                throw new VerificationCodeException(VerificationCodeMessageConstant.CODE_INVALID);
            }
            user = findOrRegister(email);
            if (user == null) {
                throw new UserException(UserMessageConstant.USER_CREATE_FAILED);
            }
        }
        return sessions.createSession(user);
    }

    /**
     * 设置和重置都必须验证邮箱，未注册的邮箱不会创建账号
     * @param form 邮箱、验证码和新密码
     */
    @Transactional("reviewTransactionManager")
    public void setPassword(LoginFormDTO form) {
        String email = normalizeEmail(form.getEmail());
        if (RegexUtils.isEmailInvalid(email)) {
            throw new EmailException(EmailMessageConstant.EMAIL_INVALID);
        }
        // 仅设置或重置时检查复杂度，未通过时保留验证码。
        if (!validPasswordLength(form.getPassword()) || !PASSWORD_TYPES.matcher(form.getPassword()).matches()) {
            throw new PasswordException(PasswordMessageConstant.PASSWORD_FORMAT_INVALID);
        }
        if (!consumeCode(email, form.getCode())) {
            throw new VerificationCodeException(VerificationCodeMessageConstant.CODE_INVALID);
        }
        int rows = users.updatePassword(email,
                BCrypt.with(BCrypt.Version.VERSION_2A).hashToString(BCRYPT_COST, form.getPassword().toCharArray()));
        // 未匹配到唯一账号时，保留原有的注册提示。
        if (rows != 1) {
            throw new UserException(UserMessageConstant.USER_NOT_REGISTERED);
        }
        // 与更新同一事务读取账号编号，提交后撤销所有旧令牌的版本。
        sessions.evictRevision(users.idByEmail(email));
    }

    /**
     * 按 UTF-8 字节数检查 BCrypt 上限，保留密码中的空格
     * @param password 待校验的密码
     * @return 密码长度是否符合要求
     */
    private boolean validPasswordLength(String password) {
        return StringUtils.hasText(password) && password.codePointCount(0, password.length()) >= 8
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    /**
     * 登录和修改密码共用一次性验证码，成功后不能再次使用
     * @param email 登录邮箱
     * @param code 待校验的验证码
     * @return 验证码匹配并成功删除时返回 true
     */
    private boolean consumeCode(String email, String code) {
        return !RegexUtils.isCodeInvalid(code) && Long.valueOf(1).equals(stringRedisTemplate.execute(
                CONSUME_CODE, List.of(LoginKeys.EMAIL_CODE_KEY + emailHmacUtils.digest(email)), code));
    }

    /**
     * 发码、登录和改密使用同一邮箱摘要输入。
     * @param email 原始邮箱
     * @return 去除首尾空白的小写邮箱，缺失时返回空串
     */
    private static String normalizeEmail(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }

    /**
     * 与验证码共用安全随机源，保持原有昵称字符集和长度。
     * @return 十位小写字母或数字
     */
    private static String nicknameSuffix() {
        String alphabet = "abcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder suffix = new StringBuilder(10);
        for (int i = 0; i < 10; i++) {
            suffix.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        return suffix.toString();
    }

    /**
     * 按规范化邮箱查找用户，依靠唯一索引避免重复注册
     * @param email 规范化后的邮箱
     * @return 已有或新注册的用户，保存失败时可能为 null
     */
    private User findOrRegister(String email) {
        QueryWrapper<User> query = new QueryWrapper<User>().eq("email", email);
        User existing = users.selectOne(query, true);
        if (existing != null) {
            return existing;
        }
        User user = new User().setEmail(email)
                .setNickName(LoginKeys.USER_NICK_NAME_PREFIX + nicknameSuffix());
        try {
            return users.insert(user) > 0 ? user : null;
        } catch (DuplicateKeyException e) {
            // 只有同一邮箱已被另一请求创建时，才复用其账号。
            User registered = users.selectOne(query, true);
            if (registered == null) {
                throw e;
            }
            return registered;
        }
    }

    /**
     * 仅移除本次登录的令牌，保留其他设备的登录状态
     * @param token 当前登录令牌
     */
    public void logout(String token) {
        sessions.logout(token);
    }
}
