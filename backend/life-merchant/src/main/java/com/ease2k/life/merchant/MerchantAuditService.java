package com.ease2k.life.merchant;

import com.ease2k.life.common.page.PageData;
import com.ease2k.life.common.page.PageRequest;
import com.ease2k.life.merchant.constant.AuditMessageConstant;
import com.ease2k.life.merchant.exception.AuditException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;

/**
 * 审计查询按已认证角色限制门店，平台身份不参与店内账号检索。
 */
@Service
@RequiredArgsConstructor
public class MerchantAuditService {
    private final JdbcTemplate db;
    private final MerchantOperations operations;

    /**
     * 日期按数据库业务日查询，结束日包含全天。操作人编号在账号删除后仍可检索。
     * @param platform 已认证账号是否为平台角色
     * @param shopId 平台筛选的商铺编号
     * @param actor 操作人编号或账号
     * @param action 审计事件代码
     * @param from 起始日期
     * @param to 截止日期
     * @param page 页码
     * @param pageSize 页大小
     * @return 本页审计记录
     * @throws AuditException 筛选条件不合法或超出门店范围
     */
    public PageData<Map<String, Object>> list(boolean platform, Long shopId, String actor, String action,
                                               LocalDate from, LocalDate to, int page, int pageSize) {
        PageRequest pagination = new PageRequest(page, pageSize);
        if (!pagination.isValid(100) || actor.length() > 64 || action.length() > 40
                || (shopId != null && shopId < 1) || (from != null && to != null && to.isBefore(from))) {
            throw new AuditException(AuditMessageConstant.FILTER);
        }
        if (!platform) {
            Long current = operations.current();
            if (current == null || (shopId != null && !current.equals(shopId))) {
                throw new AuditException(AuditMessageConstant.FILTER);
            }
            shopId = current;
        }
        var args = new ArrayList<Object>();
        // 平台账号即使挂靠原餐厅也不进入店长的账号检索范围。
        String sql = " FROM life_audit a LEFT JOIN life_employee e ON a.actor_id=e.id"
                + (platform ? "" : " AND e.permission_mask<>" + operations.platformMask()) + " WHERE 1=1";
        if (shopId != null) {
            sql += " AND a.merchant_id=?";
            args.add(shopId);
        }
        if (!actor.isBlank()) {
            sql += " AND (CAST(a.actor_id AS CHAR)=? OR e.username=?)";
            args.add(actor.strip());
            args.add(actor.strip());
        }
        if (!action.isBlank()) {
            sql += " AND a.action=?";
            args.add(action);
        }
        if (from != null) {
            sql += " AND a.occurred_at>=?";
            args.add(from);
        }
        if (to != null) {
            sql += " AND a.occurred_at<DATE_ADD(?, INTERVAL 1 DAY)";
            args.add(to);
        }
        long total = Objects.requireNonNull(db.queryForObject("SELECT COUNT(*)" + sql, Long.class, args.toArray()));
        args.add(pageSize);
        args.add(pagination.offset());
        var rows = db.queryForList("SELECT a.id,a.merchant_id AS shopId,a.actor_id AS actorId,e.username,"
                + "a.action,CAST(a.target_id AS CHAR) AS targetId,a.detail,"
                + "DATE_FORMAT(a.occurred_at,'%Y-%m-%d %H:%i:%s') AS occurredAt"
                + sql + " ORDER BY a.occurred_at DESC,a.id DESC LIMIT ? OFFSET ?", args.toArray());
        return new PageData<>(total, rows);
    }
}
