package com.ease2k.life.takeout.authorization;

import at.favre.lib.crypto.bcrypt.BCrypt;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.regex.Pattern;

/**
 * 员工自助改密、开户和管理员重置共用的密码策略。
 */
public final class EmployeePasswords {
    // BCrypt 工作因子与原有账号保持一致，随机初始密码使用 20 个可打印字符。
    private static final int BCRYPT_COST = 12;
    private static final int INITIAL_PASSWORD_LENGTH = 20;
    private static final String INITIAL_PASSWORD_CHARACTERS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!@#$%&*+-=?_";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Pattern PASSWORD_DIGIT = Pattern.compile("[0-9]");
    private static final Pattern PASSWORD_UPPERCASE = Pattern.compile("[A-Z]");
    private static final Pattern PASSWORD_LOWERCASE = Pattern.compile("[a-z]");
    private static final Pattern PASSWORD_SPECIAL_CHARACTER = Pattern.compile("\\p{Punct}");

    /**
     * 密码策略不保存单个账号的状态。
     */
    private EmployeePasswords() {}

    /**
     * 创建与重置账号时共用同一随机密码策略。
     * @return 仅在成功响应中返回一次的密码
     */
    public static String generateInitialPassword() {
        char[] characters = new char[INITIAL_PASSWORD_LENGTH];
        String password;
        do {
            for (int i = 0; i < characters.length; i++) {
                int index = SECURE_RANDOM.nextInt(INITIAL_PASSWORD_CHARACTERS.length());
                characters[i] = INITIAL_PASSWORD_CHARACTERS.charAt(index);
            }
            password = new String(characters);
        } while (!hasRequiredPasswordCharacters(password));
        return password;
    }

    /**
     * 核对数字、大小写字母与英文标点是否齐全。
     * @param password 非空密码
     * @return 是否符合字符要求
     */
    public static boolean hasRequiredPasswordCharacters(String password) {
        return PASSWORD_DIGIT.matcher(password).find()
                && PASSWORD_UPPERCASE.matcher(password).find()
                && PASSWORD_LOWERCASE.matcher(password).find()
                && PASSWORD_SPECIAL_CHARACTER.matcher(password).find();
    }

    /**
     * 每次写入密码生成独立随机盐。
     * @param passwordBytes 密码的 UTF-8 字节
     * @return BCrypt 哈希
     */
    public static String hashPassword(byte[] passwordBytes) {
        byte[] hash = BCrypt.with(BCrypt.Version.VERSION_2B).hash(BCRYPT_COST, passwordBytes);
        return new String(hash, StandardCharsets.US_ASCII);
    }
}
