package com.ease2k.life.review.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.stream.IntStream;

import static com.ease2k.life.review.utils.RedisConstants.USER_SIGN_KEY;

/**
 * 每个用户每月使用一个 Redis 位图，保留历史月份以支持跨月统计
 */
@Service
@RequiredArgsConstructor
public class SignService {

    private final StringRedisTemplate redis;

    /**
     * 将当天对应的位置为一
     * @param userId 登录用户 ID
     * @param today 服务端业务日期
     */
    public void sign(long userId, LocalDate today) {
        // 每月一号对应偏移量零，并发重试只会设置同一位。
        redis.opsForValue().setBit(key(userId, today), today.getDayOfMonth() - 1L, true);
    }

    /**
     * 从今天倒数，遇到首个未签到日即停止
     * @param userId 登录用户 ID
     * @param today 服务端业务日期
     * @return 包含今天的连续签到天数
     */
    public int count(long userId, LocalDate today) {
        int total = 0;
        LocalDate end = today;
        while (true) {
            int days = end.getDayOfMonth();
            // 只读月初至截止日，最低位对应截止日。缺失的键由 Redis 按全零读取。
            var command = BitFieldSubCommands.create()
                    .get(BitFieldSubCommands.BitFieldType.unsigned(days)).valueAt(0);
            long bits = redis.opsForValue().bitField(key(userId, end), command).getFirst();
            int streak = Long.numberOfTrailingZeros(~bits);
            total += streak;
            if (streak < days) {
                return total;
            }
            // 本段全部签到才查上月，日期运算自动处理跨年和闰日。
            end = end.minusDays(days);
        }
    }

    /**
     * 一次读取当月位图，按自然日返回已签到日期
     * @param userId 当前登录用户
     * @param end 本月为今天，历史月份为月末
     * @return 升序的月内日期
     */
    public List<Integer> signedDays(long userId, LocalDate end) {
        int days = end.getDayOfMonth();
        var command = BitFieldSubCommands.create()
                .get(BitFieldSubCommands.BitFieldType.unsigned(days)).valueAt(0);
        long bits = redis.opsForValue().bitField(key(userId, end), command).getFirst();
        // 首日对应本次读取的最高位，不能按机器字长倒序。
        return IntStream.rangeClosed(1, days)
                .filter(day -> (bits & (1L << (days - day))) != 0).boxed().toList();
    }

    /**
     * 按用户和自然月隔离签到记录
     * @param userId 登录用户 ID
     * @param date 业务日期
     * @return 月度签到键
     */
    private String key(long userId, LocalDate date) {
        return USER_SIGN_KEY + userId + ":" + YearMonth.from(date);
    }
}
