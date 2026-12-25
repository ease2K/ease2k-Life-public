package com.ease2k.life.server;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.server.exception.OrderRefundException;
import com.ease2k.life.common.page.PageRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.math.BigDecimal;
import java.util.Map;

import static com.ease2k.life.server.constant.OrderRefundMessageConstant.*;

/**
 * 每单一笔售后。原始支付和履约事实保持不变，只有 REFUNDED 计入模拟退款。
 */
@Service
@RequiredArgsConstructor
public class OrderRefunds {
    private final JdbcTemplate db;
    private static final String OWN = """
            o.id=? AND o.merchant_id=? AND o.user_id=? AND o.status=5 AND o.pay_status=1
            AND o.pay_method=3 AND o.amount>0
            """;
    private static final String FIELDS = """
            r.state,r.amount,r.reason,r.merchant_note AS merchantNote,r.appeal,r.platform_note AS platformNote,
            DATE_FORMAT(r.created_at,'%Y-%m-%d %H:%i') AS createdAt,
            DATE_FORMAT(r.merchant_at,'%Y-%m-%d %H:%i') AS merchantAt,
            DATE_FORMAT(r.appealed_at,'%Y-%m-%d %H:%i') AS appealedAt,
            DATE_FORMAT(r.platform_at,'%Y-%m-%d %H:%i') AS platformAt
            """;

    /**
     * 退款申请只接收金额和原因。
     * @param amount 申请金额，单位元
     * @param reason 申请原因
     */
    public record Application(String amount, String reason) {}

    /**
     * 审核只能全额接受或拒绝本次申请，不允许变更申请金额。
     * @param decision APPROVE 或 REJECT
     * @param note 给顾客的说明
     */
    public record Decision(String decision, String note) {}

    /**
     * 只展示本人售后进度，不包含内部员工身份。
     * @param id 订单主键
     * @return 实付金额和可选的退款记录
     * @throws OrderRefundException 订单无权访问或不支持售后
     */
    public Map<String, Object> mine(long id) {
        var rows = db.queryForList("SELECT o.amount AS paid," + FIELDS + """
                FROM life_orders o LEFT JOIN life_order_refund r ON r.order_id=o.id AND r.merchant_id=o.merchant_id
                WHERE
                """ + OWN, id, MerchantScope.current(), BaseContext.requireCurrentId());
        if (rows.isEmpty()) throw new OrderRefundException(ORDER);
        return rows.getFirst();
    }

    /**
     * 按扣券后的实付金额校验，订单主键防止并发申请或重复退款。
     * @param id 订单主键
     * @param input 顾客申请
     * @throws OrderRefundException 金额或原因非法、订单不符合条件或已申请
     */
    @Transactional
    public void apply(long id, Application input) {
        if (input.amount() == null || !input.amount().matches("[0-9]{1,10}([.][0-9]{1,2})?")) {
            throw new OrderRefundException(AMOUNT);
        }
        var amount = new BigDecimal(input.amount());
        long shop = MerchantScope.current();
        // 与平台停用串行，避免店铺停用后新增无人处理的申请。
        if (db.queryForList("SELECT shop_id FROM life_merchant WHERE shop_id=? AND enabled=1 FOR SHARE",
                Long.class, shop).isEmpty()) throw new OrderRefundException(ORDER);
        var paid = db.queryForList("SELECT o.amount FROM life_orders o WHERE " + OWN + " FOR UPDATE",
                BigDecimal.class, id, shop, BaseContext.requireCurrentId());
        if (paid.isEmpty()) throw new OrderRefundException(ORDER);
        if (amount.signum() <= 0 || amount.compareTo(paid.getFirst()) > 0) throw new OrderRefundException(AMOUNT);
        try {
            db.update("""
                    INSERT INTO life_order_refund(order_id,merchant_id,amount,reason,state,created_at)
                    VALUES(?,?,?,?,'PENDING',UTC_TIMESTAMP(3)+INTERVAL 8 HOUR)
                    """, id, shop, amount, text(input.reason()));
        } catch (DuplicateKeyException duplicate) {
            throw new OrderRefundException(CHANGED);
        }
    }

    /**
     * 仅商家拒绝后允许本人申诉一次，原审核说明保留。
     * @param id 订单主键
     * @param reason 申诉理由
     * @throws OrderRefundException 说明无效或状态不允许
     */
    public void appeal(long id, String reason) {
        if (db.update("""
                UPDATE life_order_refund r JOIN life_orders o ON o.id=r.order_id AND o.merchant_id=r.merchant_id
                SET r.state='APPEALED',r.appeal=?,r.appealed_at=UTC_TIMESTAMP(3)+INTERVAL 8 HOUR
                WHERE r.state='REJECTED' AND
                """ + OWN, text(reason), id, MerchantScope.current(), BaseContext.requireCurrentId()) != 1) {
            throw new OrderRefundException(CHANGED);
        }
    }

    /**
     * 商家只读本店，平台仅可查看已申诉记录。待处理的申请优先。
     * @param page 分页条件
     * @param platform 平台专用控制器传入真值
     * @return 售后列表与总数
     * @throws OrderRefundException 分页无效
     */
    @Transactional(readOnly = true)
    public Map<String, Object> list(PageRequest page, boolean platform) {
        if (!page.isValid(50)) throw new OrderRefundException(PAGE);
        String scope = " FROM life_order_refund r JOIN life_orders o ON o.id=r.order_id AND o.merchant_id=r.merchant_id"
                + (platform ? " WHERE r.appealed_at IS NOT NULL" : " WHERE r.merchant_id=?");
        var args = new java.util.ArrayList<Object>();
        if (!platform) args.add(MerchantScope.current());
        Long total = db.queryForObject("SELECT COUNT(*)" + scope, Long.class, args.toArray());
        args.add(platform ? "APPEALED" : "PENDING");
        args.add(page.size());
        args.add(page.offset());
        var rows = db.queryForList("SELECT CAST(r.order_id AS CHAR) AS orderId,r.merchant_id AS shopId,"
                + "o.number,o.amount AS paid," + FIELDS + scope
                + " ORDER BY (r.state=?) DESC,r.created_at DESC,r.order_id DESC LIMIT ? OFFSET ?", args.toArray());
        return Map.of("records", rows, "total", Objects.requireNonNull(total));
    }

    /**
     * 以原状态为条件原子裁决，写入审计失败时同时回滚退款。
     * @param id 订单主键
     * @param input 审核结论与说明
     * @param platform 是否经平台专用入口授权
     * @throws OrderRefundException 非法结论、无权操作或重复审核
     */
    @Transactional
    public void decide(long id, Decision input, boolean platform) {
        boolean approve = "APPROVE".equals(input.decision());
        if (!approve && !"REJECT".equals(input.decision())) throw new OrderRefundException(DECISION);
        long actor = BaseContext.requireCurrentId();
        String note = text(input.note());
        int updated = platform ? db.update("""
                UPDATE life_order_refund SET state=?,platform_note=?,platform_by=?,platform_at=UTC_TIMESTAMP(3)+INTERVAL 8 HOUR
                WHERE order_id=? AND state='APPEALED'
                """, approve ? "REFUNDED" : "CLOSED", note, actor, id)
                : db.update("""
                UPDATE life_order_refund SET state=?,merchant_note=?,merchant_by=?,merchant_at=UTC_TIMESTAMP(3)+INTERVAL 8 HOUR
                WHERE order_id=? AND merchant_id=? AND state='PENDING'
                """, approve ? "REFUNDED" : "REJECTED", note, actor, id, MerchantScope.current());
        if (updated != 1) throw new OrderRefundException(CHANGED);
        // 审计仅记金额和决策角色，说明可能包含顾客隐私。
        db.update("""
                INSERT INTO life_audit(merchant_id,actor_id,action,target_id,detail)
                SELECT merchant_id,?,?,order_id,amount FROM life_order_refund WHERE order_id=?
                """, actor, (platform ? "APPEAL_" : "REFUND_") + input.decision(), id);
    }

    /**
     * 过滤空白和不可见字符，按 Unicode 码点计长。
     * @param raw 原始说明
     * @return 去除首尾空白的说明
     * @throws OrderRefundException 说明无效
     */
    private String text(String raw) {
        String value = raw == null ? "" : raw.strip();
        if (value.codePointCount(0, value.length()) > 300
                || value.codePoints().noneMatch(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c)
                    && Character.getType(c) != Character.FORMAT)
                || value.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')) {
            throw new OrderRefundException(NOTE);
        }
        return value;
    }
}
