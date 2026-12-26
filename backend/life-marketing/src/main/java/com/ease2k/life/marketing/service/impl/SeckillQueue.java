package com.ease2k.life.marketing.service.impl;

import com.ease2k.life.marketing.entity.SeckillVoucher;
import com.ease2k.life.marketing.entity.Voucher;
import com.ease2k.life.marketing.exception.IdGenerationException;
import com.ease2k.life.marketing.exception.VoucherException;
import com.ease2k.life.marketing.utils.RedisIdWorker;
import com.ease2k.life.marketing.mapper.SeckillVoucherMapper;
import com.ease2k.life.marketing.mapper.VoucherMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.*;
import java.util.List;

import static com.ease2k.life.marketing.constant.VoucherMessageConstant.*;

/**
 * 秒杀库存预扣与订单消息管理
 */
@Component
@RequiredArgsConstructor
public class SeckillQueue {
    // 数据库中的活动时间按北京时间解释，与前端倒计时保持一致。
    static final ZoneOffset ZONE = ZoneOffset.ofHours(8);
    // 统一使用 {seckill} 哈希标签，让脚本访问的键落在同一个 Redis 槽。
    private static final String PREFIX = "review:{seckill}:";
    // 所有秒杀券共用的订单消息流。
    static final String STREAM = PREFIX + "orders";
    // 负责将订单写入数据库的消费组。
    static final String GROUP = "writers";
    // 依次用于初始化活动、预扣库存和确认消费结果。
    private static final RedisScript<Long> RELEASE = script("release");
    private static final RedisScript<Long> INIT = script("init");
    private static final RedisScript<Long> RESERVE = script("reserve");
    private static final RedisScript<Long> FINISH = script("finish");

    private final StringRedisTemplate redis;
    private final RedisIdWorker idWorker;
    private final VoucherMapper vouchers;
    private final SeckillVoucherMapper activities;

    /**
     * 加载秒杀脚本并指定返回值类型
     * @param name 不含扩展名的脚本文件名
     * @return 返回整数的 Redis 脚本
     */
    private static RedisScript<Long> script(String name) {
        return RedisScript.of(new ClassPathResource("lua/seckill/" + name + ".lua"), Long.class);
    }

    /**
     * 按用户和订单生成查询键，隔离不同账号的受理结果
     * @param user 用户 ID
     * @param id 订单 ID
     * @return 订单结果键
     */
    private String resultKey(Long user, String id) {
        return PREFIX + "result:" + user + ":" + id;
    }

    /**
     * 按 Lua 脚本约定的顺序组装 Redis 键
     * @param user 用户 ID
     * @param voucher 优惠券 ID
     * @param id 订单 ID
     * @return 活动、购买用户集合、订单流和订单结果的键列表
     */
    private List<String> keys(Long user, Long voucher, String id) {
        return List.of(PREFIX + "activity:" + voucher, PREFIX + "buyers:" + voucher, STREAM, resultKey(user, id),
                PREFIX + "pending:" + voucher);
    }

    /**
     * 活动缓存缺失时从数据库加载活动时间和剩余库存
     * @param voucher 优惠券 ID
     * @param key 活动缓存键
     * @throws VoucherException 秒杀券不存在、未上架或活动已结束
     */
    private void initialize(Long voucher, String key) {
        // 在查询数据库前记住代次。并发回补使旧快照失效，下次请求重新冷启动。
        String epoch = redis.opsForValue().get(key + ":epoch");
        Voucher info = vouchers.selectById(voucher);
        SeckillVoucher sale = activities.selectById(voucher);
        if (info == null || info.getType() != 1 || info.getStatus() != 1 || sale == null) {
            throw new VoucherException(INVALID);
        }
        long end = sale.getEndTime().toEpochSecond(ZONE);
        if (end <= Instant.now().getEpochSecond()) throw new VoucherException(ENDED);
        redis.execute(INIT, List.of(key, key + ":epoch", PREFIX + "pending:" + voucher), Long.toString(sale.getBeginTime().toEpochSecond(ZONE)),
                Long.toString(end), sale.getStock().toString(), epoch == null ? "" : epoch);
    }

    /**
     * 校验秒杀资格、预扣库存并写入订单流
     * @param user 用户 ID
     * @param voucher 优惠券 ID
     * @return 已受理的订单号
     * @throws VoucherException 活动不可用、库存不足、重复抢购或无法受理请求
     */
    public String reserve(Long user, Long voucher) {
        // 重试沿用同一订单号，转成字符串避免前端解析大整数时丢失精度。
        String id;
        try {
            id = Long.toString(idWorker.nextId());
        } catch (IdGenerationException e) {
            throw new VoucherException(BUSY);
        }
        var keys = keys(user, voucher, id);
        // 仅活动缓存缺失时加载数据库快照，沿用原订单号最多重试一次。
        for (int attempt = 0; attempt < 2; attempt++) {
            Long code = redis.execute(RESERVE, keys, user.toString(), voucher.toString(), id);
            if (code == null) break;
            switch (code.intValue()) {
                case 0 -> { return id; }
                case 1 -> initialize(voucher, keys.getFirst());
                case 2 -> throw new VoucherException(EARLY);
                case 3 -> throw new VoucherException(ENDED);
                case 4 -> throw new VoucherException(DUPLICATE);
                case 5 -> throw new VoucherException(SOLD_OUT);
                default -> throw new VoucherException(BUSY);
            }
        }
        throw new VoucherException(BUSY);
    }

    /**
     * 查询当前用户的订单处理状态
     * @param user 用户 ID
     * @param id 订单 ID
     * @return Redis 中的处理状态，结果不存在或已过期时返回 null
     */
    public String state(Long user, Long id) {
        return redis.opsForValue().get(resultKey(user, id.toString()));
    }

    /**
     * 根据落库结果处理预扣库存并确认消息
     * @param user 用户 ID
     * @param voucher 优惠券 ID
     * @param id 订单 ID
     * @param state 数据库事务返回的处理状态
     * @param message Redis Stream 消息 ID
     */
    public void finish(Long user, Long voucher, String id, String state, String message) {
        redis.execute(FINISH, keys(user, voucher, id), user.toString(), state, GROUP, message, id);
    }

    /**
     * 仅在预扣已经落定时失效活动快照，保留购买集合。重投不会重复增加库存。
     * @param voucher 活动编号
     * @return 是否已完成失效
     */
    public boolean release(long voucher) {
        String key = PREFIX + "activity:" + voucher;
        return Long.valueOf(1).equals(redis.execute(RELEASE,
                List.of(key, key + ":epoch", PREFIX + "pending:" + voucher), java.util.UUID.randomUUID().toString()));
    }
}
