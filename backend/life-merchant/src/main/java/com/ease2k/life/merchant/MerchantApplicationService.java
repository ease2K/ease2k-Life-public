package com.ease2k.life.merchant;

import com.ease2k.life.common.page.PageData;
import com.ease2k.life.common.page.PageRequest;
import com.ease2k.life.merchant.exception.OnboardingException;
import com.ease2k.life.merchant.mapper.ShopMapper;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.List;
import java.util.Map;

import static com.ease2k.life.merchant.constant.OnboardingMessageConstant.*;

/**
 * 点评用户申请已有商铺的外卖服务，平台核实经营权后开通。
 */
@Service
public class MerchantApplicationService {
    private final JdbcTemplate db;
    private final ShopMapper shops;
    private final PlatformShopService platform;
    private final MerchantOperations operations;
    private final TransactionTemplate tx;

    // 直接开通或另一申请获批后，剩余待审记录随门店存在而关闭，停用也不能再次申请。
    private static final String STATE = "IF(a.state='PENDING' AND m.shop_id IS NOT NULL,'CLOSED',a.state)";
    private static final String SOURCE = " FROM life_merchant_application a LEFT JOIN life_merchant m ON m.shop_id=a.shop_id ";
    private static final String SUMMARY = "SELECT a.id,a.shop_id AS shopId,a.shop_name AS shopName,"
            + "a.address,a.note,a.username,DATE_FORMAT(a.created_at,'%Y-%m-%d %H:%i') AS createdAt,"
            + "DATE_FORMAT(a.reviewed_at,'%Y-%m-%d %H:%i') AS reviewedAt," + STATE + " AS state";

    /**
     * 点评资料在外卖写事务开始前读取。
     * @param db 外卖库
     * @param shops 点评商铺查询
     * @param platform 门店开通服务
     * @param operations 已认证员工上下文
     * @param manager 外卖事务管理器
     */
    public MerchantApplicationService(JdbcTemplate db, ShopMapper shops, PlatformShopService platform,
                                MerchantOperations operations, @Qualifier("transactionManager") PlatformTransactionManager manager) {
        this.db = db;
        this.shops = shops;
        this.platform = platform;
        this.operations = operations;
        this.tx = new TransactionTemplate(manager);
    }

    /**
     * 商铺和申请人由路径及登录态决定。
     * @param contact 联系人
     * @param phone 联系手机
     * @param statement 经营关系说明
     */
    public record Form(String contact, String phone, String statement) {}

    /**
     * 独立商家沿用本人账号，历史门店由平台指定店长。
     * @param decision APPROVE 或 REJECT
     * @param note 申请人可见的审核意见
     * @param username 通过时分配的账号
     */
    public record Decision(String decision, String note, String username) {}

    /**
     * 同一用户被驳回后可重新申请，保留每次的商铺快照。
     * @param user 登录用户编号
     * @param shop 商铺编号
     * @param form 联系资料
     * @throws OnboardingException 资料无效、重复申请或已开通
     */
    public void apply(long user, long shop, Form form) {
        if (form.contact() == null || form.contact().isBlank() || form.contact().length() > 40
                || form.phone() == null || !form.phone().matches("1[3-9][0-9]{9}")
                || form.statement() == null || form.statement().isBlank() || form.statement().length() > 300) {
            throw new OnboardingException(INVALID);
        }
        var owner = platform.owners(List.of(shop)).get(shop);
        if (owner != null && user != -owner.account()) throw new OnboardingException(OWNER_ONLY);
        var target = shops.selectById(shop);
        if (target == null || target.getName() == null || target.getName().isBlank() || target.getName().length() > 128
                || target.getAddress() == null || target.getAddress().isBlank() || target.getAddress().length() > 255) {
            throw new OnboardingException(SHOP);
        }
        try {
            tx.executeWithoutResult(status -> {
                // 锁定门店主键或空隙，避免开通已提交后仍接收新申请。
                if (!db.queryForList("SELECT shop_id FROM life_merchant WHERE shop_id=? FOR SHARE", shop).isEmpty()) {
                    throw new OnboardingException(SHOP);
                }
                db.update("""
                        INSERT INTO life_merchant_application
                        (shop_id,applicant_id,shop_name,address,contact,phone,statement,created_at)
                        VALUES(?,?,?,?,?,?,?,UTC_TIMESTAMP(3)+INTERVAL 8 HOUR)
                        """, shop, user, target.getName(), target.getAddress(), form.contact().strip(),
                        form.phone(), form.statement().strip());
            });
        } catch (DuplicateKeyException duplicate) {
            throw new OnboardingException(DUPLICATE);
        }
    }

    /**
     * 仅返回本人的申请进度，不回传联系方式和员工信息。
     * @param user 登录用户编号
     * @param shop 指定商铺，空值表示全部
     * @param page 分页条件
     * @return 申请记录
     * @throws OnboardingException 分页无效
     */
    public Map<String, Object> mine(long user, Long shop, PageRequest page) {
        var result = list(SUMMARY, " WHERE a.applicant_id=? AND (? IS NULL OR a.shop_id=?)", page, user, shop, shop);
        // 停用店也保留原账号，只允许恢复服务，不能通过重新申请绕开停用。
        boolean registered = shop != null && !db.queryForList("SELECT shop_id FROM life_merchant WHERE shop_id=?", shop).isEmpty();
        return Map.of("records", result.records(), "total", result.total(), "registered", registered);
    }

    /**
     * 平台审核队列按状态筛选，只有平台可查联系资料。
     * @param state 申请状态或 ALL
     * @param page 分页条件
     * @return 审核队列
     * @throws OnboardingException 状态或分页无效
     */
    public PageData<Map<String, Object>> queue(String state, PageRequest page) {
        if (!List.of("ALL", "PENDING", "APPROVED", "REJECTED", "CLOSED").contains(state)) {
            throw new OnboardingException(QUERY);
        }
        var result = list(SUMMARY + ",a.applicant_id AS applicantId,a.contact,a.phone,a.statement,a.reviewer_id AS reviewerId",
                " WHERE (?='ALL' OR " + STATE + "=?)", page, state, state);
        var identities = platform.owners(result.records().stream()
                .map(row -> ((Number) row.get("shopId")).longValue()).toList());
        for (var row : result.records()) {
            long applicant = ((Number) row.remove("applicantId")).longValue();
            var owner = identities.get(((Number) row.get("shopId")).longValue());
            if (owner != null) {
                row.put("merchantUsername", owner.username());
                row.put("applicantIsMerchant", applicant == -owner.account());
            }
        }
        return result;
    }

    /**
     * 先按访问范围筛选再分页，避免暴露其他申请人的记录总数。
     * @param columns 固定投影
     * @param where 固定筛选条件
     * @param page 分页参数
     * @param args 绑定参数
     * @return 按申请编号倒序的结果
     * @throws OnboardingException 分页无效
     */
    private PageData<Map<String, Object>> list(String columns, String where, PageRequest page, Object... args) {
        if (!page.isValid(50)) throw new OnboardingException(QUERY);
        long count = Objects.requireNonNull(db.queryForObject("SELECT COUNT(*)" + SOURCE + where, Long.class, args));
        var params = java.util.Arrays.copyOf(args, args.length + 2);
        params[args.length] = page.size();
        params[args.length + 1] = page.offset();
        return new PageData<>(count, db.queryForList(columns + SOURCE + where
                + " ORDER BY a.id DESC LIMIT ? OFFSET ?", params));
    }

    /**
     * 通过时复用开通事务，驳回时独立提交。审核意见与操作日志原子写入。
     * @param id 申请编号
     * @param input 平台审核内容
     * @return 仅历史门店审批通过时返回初始密码
     * @throws OnboardingException 参数无效、申请过期或商铺资料变化
     * @throws com.ease2k.life.merchant.exception.PlatformShopException 账号冲突或开通失败
     */
    public String decide(long id, Decision input) {
        boolean approve = "APPROVE".equals(input.decision());
        if ((!approve && !"REJECT".equals(input.decision())) || input.note() == null
                || input.note().isBlank() || input.note().length() > 300) throw new OnboardingException(DECISION);
        var rows = db.queryForList("SELECT a.shop_id,a.shop_name,a.address,a.applicant_id" + SOURCE
                + " WHERE a.id=? AND a.state='PENDING' AND m.shop_id IS NULL", id);
        if (rows.isEmpty()) throw new OnboardingException(CHANGED);
        var row = rows.getFirst();
        long shop = ((Number) Objects.requireNonNull(row.get("shop_id"))).longValue();
        if (!approve) {
            tx.executeWithoutResult(status -> {
                if (!db.queryForList("SELECT shop_id FROM life_merchant WHERE shop_id=? FOR SHARE", shop).isEmpty()) {
                    throw new OnboardingException(CHANGED);
                }
                finish(id, shop, input, false);
            });
            return null;
        }
        // 审批时重新读取归属并核对申请人编号，拒绝第三方以旧申请抢占已认证店铺。
        var owner = platform.owners(List.of(shop)).get(shop);
        if (owner != null && ((Number) Objects.requireNonNull(row.get("applicant_id"))).longValue() != -owner.account()) {
            throw new OnboardingException(OWNER_ONLY);
        }
        Decision decision = owner == null ? input : new Decision(input.decision(), input.note(), owner.username());
        return platform.activate(shop, decision.username(), current -> {
            if (!current.getName().equals(row.get("shop_name")) || !current.getAddress().equals(row.get("address"))) {
                throw new OnboardingException(SNAPSHOT);
            }
            finish(id, shop, decision, true);
        });
    }

    /**
     * 竞争审批只允许一个待审状态更新成功，审计不保存联系资料或审核正文。
     * @param id 申请编号
     * @param shop 门店编号
     * @param input 审核内容
     * @param approve 是否批准
     * @throws OnboardingException 申请已处理
     */
    private void finish(long id, long shop, Decision input, boolean approve) {
        Long actor = operations.actor();
        if (actor == null || db.update("""
                UPDATE life_merchant_application SET state=?,note=?,username=?,reviewer_id=?,
                  reviewed_at=UTC_TIMESTAMP(3)+INTERVAL 8 HOUR WHERE id=? AND shop_id=? AND state='PENDING'
                """, approve ? "APPROVED" : "REJECTED", input.note().strip(), approve ? input.username() : null,
                actor, id, shop) != 1) throw new OnboardingException(CHANGED);
        db.update("INSERT INTO life_audit(merchant_id,actor_id,action,target_id) VALUES(?,?,?,?)",
                shop, actor, approve ? "ONBOARD_APPROVE" : "ONBOARD_REJECT", id);
    }
}
