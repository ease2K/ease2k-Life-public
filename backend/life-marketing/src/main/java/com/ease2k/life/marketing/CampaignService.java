package com.ease2k.life.marketing;

import com.ease2k.life.common.page.PageRequest;
import com.ease2k.life.marketing.constant.CampaignMessageConstant;
import com.ease2k.life.marketing.exception.CampaignException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;

/**
 * 店长管理本店外卖券。发布后冻结优惠规则，暂停和停止只控制新的领取。
 */
@Service
@RequiredArgsConstructor
public class CampaignService {
    private final JdbcTemplate db;
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    // 比对上次读取的活动内容，避免另一名店长改稿后从旧页面发布。领取数量不影响管理操作。
    private static final String EXPECTED = """
            CONCAT_WS('|',issue_state,minimum,discount,starts,expires,
                COALESCE(quantity,0),COALESCE(budget,0),title)
            """;

    /**
     * 先限定本店当前页，再汇总领取状态。返券不计入已核销和实际优惠支出。
     * @param shop 当前门店
     * @param page 页码和页长
     * @return 活动、预算与核销统计
     * @throws CampaignException 分页参数非法
     */
    @Transactional(transactionManager = "transactionManager", readOnly = true)
    public Map<String, Object> list(long shop, PageRequest page) {
        if (!page.isValid(50)) throw new CampaignException(CampaignMessageConstant.PAGE);
        var total = db.queryForObject("SELECT COUNT(*) FROM life_coupon WHERE merchant_id=?", Long.class, shop);
        var rows = db.queryForList("""
                WITH current_page AS (
                    SELECT id,title,minimum,discount,starts,expires,quantity,budget,claimed,issue_state,
                           LEAST(COALESCE(quantity,budget DIV discount),COALESCE(budget DIV discount,quantity)) AS capacity,
                """ + EXPECTED + """
                           AS expected FROM life_coupon WHERE merchant_id=? ORDER BY id DESC LIMIT ? OFFSET ?
                ), stats AS (
                    SELECT a.coupon_id,SUM(a.state='USED') AS redeemed,SUM(a.state='LOCKED') AS lockedCount,
                           SUM(a.state='RETURNED') AS returnedCount,SUM(IF(a.state='USED',a.discount,0)) AS cost
                    FROM current_page p JOIN life_coupon_claim a ON a.coupon_id=p.id GROUP BY a.coupon_id
                )
                SELECT p.id,p.title,p.minimum,p.discount,p.quantity,p.budget,p.claimed,p.capacity,p.expected,
                       DATE_FORMAT(p.starts,'%Y-%m-%dT%H:%i') AS starts,DATE_FORMAT(p.expires,'%Y-%m-%dT%H:%i') AS expires,
                       p.issue_state AS issueState,
                       CASE WHEN p.issue_state IN ('DRAFT','STOPPED') THEN p.issue_state
                            WHEN p.expires<=UTC_TIMESTAMP()+INTERVAL 8 HOUR THEN 'EXPIRED'
                            WHEN p.issue_state='PAUSED' THEN 'PAUSED'
                            WHEN p.starts>UTC_TIMESTAMP()+INTERVAL 8 HOUR THEN 'SCHEDULED'
                            WHEN p.claimed>=p.capacity THEN 'EXHAUSTED' ELSE 'ACTIVE' END AS status,
                       COALESCE(s.redeemed,0) AS redeemed,COALESCE(s.lockedCount,0) AS lockedCount,
                       COALESCE(s.returnedCount,0) AS returnedCount,COALESCE(s.cost,0) AS cost
                FROM current_page p LEFT JOIN stats s ON s.coupon_id=p.id ORDER BY p.id DESC
                """, shop, page.size(), page.offset());
        return Map.of("total", Objects.requireNonNull(total), "records", rows);
    }

    /**
     * 仅创建未公开草稿，活动编号和审计记录使用同一事务连接。
     * @param shop 登录员工所属门店
     * @param input 活动内容
     * @return 草稿编号
     * @throws CampaignException 活动参数非法
     */
    @Transactional(transactionManager = "transactionManager")
    public long create(long shop, CampaignInput input) {
        input.validate(LocalDateTime.now(BEIJING));
        db.update("""
                INSERT INTO life_coupon(merchant_id,title,minimum,discount,quantity,budget,starts,expires,issue_state)
                VALUES(?,?,?,?,?,?,?,?,'DRAFT')
                """, shop, input.title().strip(), input.minimum(), input.discount(), input.quantity(),
                input.budget(), input.starts(), input.expires());
        long id = Objects.requireNonNull(db.queryForObject("SELECT LAST_INSERT_ID()", Long.class));
        audit(shop, id, "CREATE");
        return id;
    }

    /**
     * 只允许更新本店尚未发布、且内容与打开编辑器时一致的草稿。
     * @param shop 当前门店
     * @param id 活动编号
     * @param expected 上次读取的活动内容标识
     * @param input 修改后的草稿
     * @throws CampaignException 内容无效或草稿已变化
     */
    @Transactional(transactionManager = "transactionManager")
    public void edit(long shop, long id, String expected, CampaignInput input) {
        if (input == null) throw new CampaignException(CampaignMessageConstant.CHANGED);
        input.validate(LocalDateTime.now(BEIJING));
        int changed = db.update("""
                UPDATE life_coupon SET title=?,minimum=?,discount=?,quantity=?,budget=?,starts=?,expires=?
                WHERE id=? AND merchant_id=? AND issue_state='DRAFT' AND CAST(
                """ + EXPECTED + " AS BINARY)=CAST(? AS BINARY)", input.title().strip(), input.minimum(), input.discount(),
                input.quantity(), input.budget(), input.starts(), input.expires(), id, shop, expected);
        if (changed != 1) throw new CampaignException(CampaignMessageConstant.CHANGED);
        audit(shop, id, "EDIT");
    }

    /**
     * 根据原状态做条件更新，终止后不能再恢复，过期活动也不能重新发布。
     * @param shop 当前门店
     * @param id 活动编号
     * @param action 发布、暂停、恢复或停止
     * @param expected 页面读取的活动内容标识
     * @throws CampaignException 未授权的状态转换或活动已变化
     */
    @Transactional(transactionManager = "transactionManager")
    public void change(long shop, long id, String action, String expected) {
        String from = switch (action) {
            case "publish" -> "issue_state='DRAFT'";
            case "pause" -> "issue_state='PUBLISHED'";
            case "resume" -> "issue_state='PAUSED'";
            case "stop" -> "issue_state IN ('PUBLISHED','PAUSED')";
            default -> throw new CampaignException(CampaignMessageConstant.CHANGED);
        };
        String next = switch (action) {
            case "pause" -> "PAUSED";
            case "stop" -> "STOPPED";
            default -> "PUBLISHED";
        };
        int changed = db.update("UPDATE life_coupon SET issue_state=? WHERE merchant_id=? AND id=? AND " + from
                + " AND expires>UTC_TIMESTAMP()+INTERVAL 8 HOUR AND CAST(" + EXPECTED + " AS BINARY)=CAST(? AS BINARY)",
                next, shop, id, expected);
        if (changed != 1) throw new CampaignException(CampaignMessageConstant.CHANGED);
        audit(shop, id, action.toUpperCase(java.util.Locale.ROOT));
    }

    /**
     * 审计主体从当前连接已认证的员工上下文取得，拒绝记录客户端提供的操作者。
     * @param shop 当前门店
     * @param id 活动编号
     * @param action 受控操作码
     */
    private void audit(long shop, long id, String action) {
        db.update("INSERT INTO life_audit(merchant_id,actor_id,action,target_id) VALUES(?,@life_actor,?,?)",
                shop, "CAMPAIGN_" + action, id);
    }
}
