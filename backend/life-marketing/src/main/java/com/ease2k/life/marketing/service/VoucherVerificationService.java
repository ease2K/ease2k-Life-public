package com.ease2k.life.marketing.service;

import com.ease2k.life.marketing.entity.VoucherTransition;
import com.ease2k.life.marketing.exception.VoucherException;
import com.ease2k.life.marketing.exception.VoucherVerificationException;
import com.ease2k.life.marketing.mapper.VoucherOrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.ease2k.life.marketing.constant.VoucherMessageConstant.NOT_FOUND;
import static com.ease2k.life.marketing.constant.VoucherVerificationMessageConstant.INVALID;

/**
 * 短期凭证只用来定位订单，核销资格以数据库实时状态和登录门店为准。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class VoucherVerificationService {
    private static final String PREFIX = "voucher:{verify}:";
    private static final String CODE = PREFIX + "code:";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final RedisScript<Long> ISSUE = RedisScript.of(new ClassPathResource("lua/voucher-code.lua"), Long.class);
    private static final RedisScript<Long> LIMIT = RedisScript.of("""
            local n=redis.call('INCR',KEYS[1])
            if n==1 then redis.call('EXPIRE',KEYS[1],60) end
            return n
            """, Long.class);
    private static final RedisScript<Long> CLEAR = RedisScript.of("""
            if redis.call('GET',KEYS[1]) == ARGV[1] then redis.call('DEL',KEYS[1]) end
            if redis.call('GET',KEYS[2]) == ARGV[2] then redis.call('DEL',KEYS[2]) end
            return 1
            """, Long.class);
    private final VoucherOrderMapper orders;
    private final StringRedisTemplate redis;

    /**
     * 发放五分钟有效的随机数字码，保留前导零。
     * @param id 订单号
     * @param user 本人编号
     * @return 核销码和有效秒数
     * @throws VoucherException 订单不可用
     */
    public Map<String, Object> issue(long id, long user) {
        if (orders.usable(id, user, null) == null) throw new VoucherException(NOT_FOUND);
        for (int i = 0; i < 4; i++) {
            String code = String.format(Locale.ROOT, "%010d", RANDOM.nextLong(10_000_000_000L));
            if (Long.valueOf(1).equals(redis.execute(ISSUE, List.of(PREFIX + "order:" + id, CODE + code),
                    Long.toString(id), code, CODE))) return Map.of("code", code, "seconds", 300);
        }
        throw new VoucherException(NOT_FOUND);
    }

    /**
     * 每位员工每分钟最多查询或确认 60 次，预览不返回顾客身份。
     * @param code 核销码
     * @param shop 当前门店
     * @param employee 当前员工
     * @return 券面快照
     * @throws VoucherVerificationException 核销码不可用
     */
    public Map<String, Object> preview(String code, long shop, long employee) {
        Long count = redis.execute(LIMIT, List.of(PREFIX + "attempt:" + employee));
        if (count == null || count > 60 || code == null || !code.matches("[0-9]{10}")) {
            throw new VoucherVerificationException(INVALID);
        }
        String id = redis.opsForValue().get(CODE + code);
        var row = id == null ? null : orders.usable(Long.parseLong(id), null, shop);
        if (row == null) throw new VoucherVerificationException(INVALID);
        return row;
    }

    /**
     * 确认时重新核验码和预览订单的绑定，提交成功后才删除凭证。
     * @param code 核销码
     * @param id 预览订单编号
     * @param shop 本店编号
     * @param employee 核销员工
     * @throws VoucherVerificationException 核销冲突
     */
    @Transactional("reviewTransactionManager")
    public void verify(String code, long id, long shop, long employee) {
        if (!Long.toString(id).equals(preview(code, shop, employee).get("id"))
                || orders.verifyTrade(id, shop, employee) != 1
                || orders.audit(id, VoucherTransition.VERIFY, "EMPLOYEE", employee, "到店核销") != 1) {
            throw new VoucherVerificationException(INVALID);
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            /**
             * Redis 中残留的码会自然到期，已核销订单不能再次使用。
             */
            @Override
            public void afterCommit() {
                try {
                    redis.execute(CLEAR, List.of(CODE + code, PREFIX + "order:" + id), Long.toString(id), code);
                } catch (DataAccessException ignored) {
                    log.warn("核销完成，凭证等待自动过期，订单 {}", id);
                }
            }
        });
    }

    /**
     * 按当前门店或平台权限读取交易列表。
     * @param shop 门店编号，平台为空
     * @param state 筛选状态
     * @param page 页号
     * @return 当前页和下一页标志
     */
    public Map<String, Object> page(Long shop, int state, int page) {
        var rows = orders.tradePage(shop, state, Math.max(0L, page - 1L) * 10);
        return Map.of("items", rows.stream().limit(10).toList(), "hasMore", rows.size() > 10);
    }

    /**
     * 限定门店读取订单快照。
     * @param id 订单编号
     * @param shop 本店编号或平台空值
     * @return 订单快照
     * @throws VoucherVerificationException 不可见
     */
    public Map<String, Object> detail(long id, Long shop) {
        var row = orders.detail(id, null, shop);
        if (row == null) throw new VoucherVerificationException(INVALID);
        return row;
    }

    /**
     * 平台按时间顺序查阅审计记录。
     * @param id 订单号
     * @return 流水
     */
    public List<Map<String, Object>> logs(long id) {
        return orders.tradeLogs(id);
    }

    /**
     * 查询排队或已重试耗尽的库存补偿。
     * @param page 页号
     * @return 分页结果
     */
    public Map<String, Object> compensations(int page) {
        var rows = orders.compensations(Math.max(0L, page - 1L) * 10);
        return Map.of("items", rows.stream().limit(10).toList(), "hasMore", rows.size() > 10);
    }
}
