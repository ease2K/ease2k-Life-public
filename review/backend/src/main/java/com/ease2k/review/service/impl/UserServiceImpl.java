package com.ease2k.review.service.impl;

import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.review.constant.EmailMessageConstant;
import com.ease2k.review.constant.LoginMessageConstant;
import com.ease2k.review.constant.PasswordMessageConstant;
import com.ease2k.review.constant.UserMessageConstant;
import com.ease2k.review.constant.VerificationCodeMessageConstant;
import com.ease2k.review.dto.LoginFormDTO;
import com.ease2k.review.dto.Result;
import com.ease2k.review.dto.UserDTO;
import com.ease2k.review.entity.User;
import com.ease2k.review.exception.EmailException;
import com.ease2k.review.exception.LoginException;
import com.ease2k.review.exception.PasswordException;
import com.ease2k.review.exception.UserException;
import com.ease2k.review.exception.VerificationCodeException;
import com.ease2k.review.mapper.UserMapper;
import com.ease2k.review.service.IUserService;
import com.ease2k.review.utils.EmailHmacUtils;
import com.ease2k.review.utils.RedisConstants;
import com.ease2k.review.utils.RegexUtils;
import com.ease2k.review.utils.SystemConstants;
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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 用户服务实现
 */
@Slf4j
@Service
@Qualifier("reviewTransactionManager")
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {

    private static final BCryptPasswordEncoder PASSWORDS = new BCryptPasswordEncoder();
    // 新密码必须包含四类字符，空白和汉字不算特殊符号。
    private static final Pattern PASSWORD_TYPES = Pattern.compile(
            "(?=.*[A-Z])(?=.*[a-z])(?=.*[0-9])(?=.*[\\p{P}\\p{S}]).*", Pattern.DOTALL);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ClassPathResource CODE_TEMPLATE =
            new ClassPathResource("templates/email/verification-code.html");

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
     * @return 发送结果
     */
    @Override
    public Result sendCode(String email) {
        email = StrUtil.trim(email).toLowerCase(Locale.ROOT);
        if (RegexUtils.isEmailInvalid(email)) {
            throw new EmailException(EmailMessageConstant.EMAIL_INVALID);
        }
        if (StrUtil.isBlank(mailFrom)) {
            throw new EmailException(EmailMessageConstant.MAIL_NOT_CONFIGURED);
        }

        // 限频和验证码复用同一摘要，两个 Redis 键都避免暴露邮箱。
        String emailDigest = emailHmacUtils.digest(email);
        String limitKey = RedisConstants.EMAIL_CODE_LIMIT_KEY + emailDigest;
        Boolean allowed = stringRedisTemplate.opsForValue().setIfAbsent(
                limitKey, "1", RedisConstants.EMAIL_CODE_LIMIT_TTL);
        if (!Boolean.TRUE.equals(allowed)) {
            throw new VerificationCodeException(VerificationCodeMessageConstant.CODE_SEND_TOO_FREQUENT);
        }

        String code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        try {
            mailSender.send(createCodeMessage(email, code));
            stringRedisTemplate.opsForValue().set(
                    RedisConstants.EMAIL_CODE_KEY + emailDigest, code,
                    RedisConstants.EMAIL_CODE_TTL);
            return Result.ok();
        } catch (IOException | MessagingException | RuntimeException e) {
            // 邮件发送或验证码缓存失败时释放频率限制，允许重试。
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
        if (StrUtil.isNotBlank(mailReplyTo)) {
            helper.setReplyTo(mailReplyTo);
        }
        helper.setSubject("【ease2k-Review】您的邮箱验证码");

        // 两种邮件正文都按分钟展示验证码的缓存有效期。
        String minutes = Long.toString(RedisConstants.EMAIL_CODE_TTL.toMinutes());
        String html = CODE_TEMPLATE.getContentAsString(StandardCharsets.UTF_8)
                .replace("{{code}}", code)
                .replace("{{minutes}}", minutes);
        String plain = """
                您好！
                请在 ease2k-Review 的登录或密码设置页面输入以下验证码：

                %s

                验证码在 %s 分钟内有效。请勿将验证码告知任何人，包括平台工作人员。
                如果您没有发起此次操作，请忽略这封邮件。

                ease2k-Review 团队
                此邮件由系统自动发送，请勿直接回复。
                """.formatted(code, minutes);
        helper.setText(plain, html);
        return message;
    }

    /**
     * 验证码和密码二选一，仅验证码登录允许注册
     * @param form 邮箱及验证码或密码
     * @return 包含登录令牌的响应
     */
    @Override
    public Result login(LoginFormDTO form) {
        String email = StrUtil.trimToEmpty(form.getEmail()).toLowerCase(Locale.ROOT);
        if (RegexUtils.isEmailInvalid(email) || (form.getCode() == null) == (form.getPassword() == null)) {
            throw new LoginException(LoginMessageConstant.LOGIN_FORM_INVALID);
        }
        User user;
        if (form.getPassword() != null) {
            if (!validPasswordLength(form.getPassword())) {
                throw new PasswordException(PasswordMessageConstant.PASSWORD_ERROR);
            }
            user = getOne(new QueryWrapper<User>().select("id", "nick_name", "icon", "password")
                    .eq("email", email));
            if (user == null || StrUtil.isBlank(user.getPassword())
                    || !PASSWORDS.matches(form.getPassword(), user.getPassword())) {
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
        return createSession(user);
    }

    /**
     * 设置和重置都必须验证邮箱，未注册的邮箱不会创建账号
     * @param form 邮箱、验证码和新密码
     * @return 密码设置结果
     */
    @Override
    public Result setPassword(LoginFormDTO form) {
        String email = StrUtil.trimToEmpty(form.getEmail()).toLowerCase(Locale.ROOT);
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
        int rows = baseMapper.updatePassword(email, PASSWORDS.encode(form.getPassword()));
        // 未匹配到唯一账号时，保留原有的注册提示。
        if (rows != 1) {
            throw new UserException(UserMessageConstant.USER_NOT_REGISTERED);
        }
        return Result.ok();
    }

    /**
     * 按 UTF-8 字节数检查 BCrypt 上限，保留密码中的空格
     * @param password 待校验的密码
     * @return 密码长度是否符合要求
     */
    private boolean validPasswordLength(String password) {
        return StrUtil.isNotBlank(password) && password.codePointCount(0, password.length()) >= 8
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
                CONSUME_CODE, List.of(RedisConstants.EMAIL_CODE_KEY + emailHmacUtils.digest(email)), code));
    }

    /**
     * 两种登录方式共用相同的令牌和用户摘要
     * @param user 已通过验证的用户
     * @return 包含登录令牌的响应
     */
    private Result createSession(User user) {
        UserDTO userDTO = new UserDTO();
        userDTO.setId(user.getId());
        userDTO.setNickName(user.getNickName());
        userDTO.setIcon(user.getIcon());
        String token = UUID.randomUUID().toString().replace("-", "");
        stringRedisTemplate.opsForValue().set(
                RedisConstants.LOGIN_USER_KEY + token, JSONUtil.toJsonStr(userDTO),
                RedisConstants.LOGIN_USER_TTL);
        return Result.ok(token);
    }

    /**
     * 按规范化邮箱查找用户，依靠唯一索引避免重复注册
     * @param email 规范化后的邮箱
     * @return 已有或新注册的用户，保存失败时可能为 null
     */
    private User findOrRegister(String email) {
        QueryWrapper<User> query = new QueryWrapper<User>().eq("email", email);
        User existing = getOne(query);
        if (existing != null) {
            return existing;
        }
        User user = new User().setEmail(email)
                .setNickName(SystemConstants.USER_NICK_NAME_PREFIX + RandomUtil.randomString(10));
        try {
            return save(user) ? user : null;
        } catch (DuplicateKeyException e) {
            // 只有同一邮箱已被另一请求创建时，才复用其账号。
            User registered = getOne(query);
            if (registered == null) {
                throw e;
            }
            return registered;
        }
    }

    /**
     * 仅移除本次登录的令牌，保留其他设备的登录状态
     * @param token 当前登录令牌
     * @return 退出结果
     */
    @Override
    public Result logout(String token) {
        stringRedisTemplate.delete(RedisConstants.LOGIN_USER_KEY + token);
        return Result.ok();
    }
}
