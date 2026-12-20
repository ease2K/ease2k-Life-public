package com.ease2k.controller.admin;

import com.ease2k.life.common.page.PageRequest;
import com.ease2k.authorization.AdminPermission;
import com.ease2k.authorization.MerchantScope;
import com.ease2k.authorization.RequiresAdminPermission;
import com.ease2k.entity.Employee;
import com.ease2k.interceptor.JwtTokenAdminInterceptor;
import com.ease2k.life.constant.AuditMessageConstant;
import com.ease2k.life.exception.AuditException;
import com.ease2k.result.PageResult;
import com.ease2k.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.ArrayList;

/**
 * 平台可跨店核查，店长只能查看本店已提交的操作。
 */
@RestController
@RequestMapping("/admin/audit")
@RequiresAdminPermission(AdminPermission.AUDIT)
@RequiredArgsConstructor
public class AuditController {
    private final JdbcTemplate db;

    /**
     * 日期按数据库业务日查询，结束日包含全天。操作人编号在账号删除后仍可检索。
     * @param employee 已认证的账号
     * @param shopId 平台筛选的商铺编号
     * @param actor 操作人编号或账号
     * @param action 审计事件代码
     * @param from 起始日期
     * @param to 截止日期
     * @param page 页码
     * @param pageSize 页大小
     * @return 不缓存的分页记录
     * @throws AuditException 筛选条件不合法或超出门店范围
     */
    @GetMapping
    public ResponseEntity<Result<PageResult>> list(
            @RequestAttribute(JwtTokenAdminInterceptor.EMPLOYEE_ACCESS_ATTRIBUTE) Employee employee,
            @RequestParam(required = false) Long shopId, @RequestParam(defaultValue = "") String actor,
            @RequestParam(defaultValue = "") String action, @RequestParam(required = false) LocalDate from,
            @RequestParam(required = false) LocalDate to, @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int pageSize) {
        PageRequest pagination = new PageRequest(page, pageSize);
        if (!pagination.isValid(100) || actor.length() > 64 || action.length() > 40
                || (shopId != null && shopId < 1) || (from != null && to != null && to.isBefore(from))) {
            throw new AuditException(AuditMessageConstant.FILTER);
        }
        if (!AdminPermission.platform(employee)) {
            Long current = MerchantScope.current();
            if (current == null || (shopId != null && !current.equals(shopId))) {
                throw new AuditException(AuditMessageConstant.FILTER);
            }
            shopId = current;
        }
        var args = new ArrayList<Object>();
        // 平台账号即使挂靠原餐厅也不进入店长的账号检索范围。
        String sql = " FROM life_audit a LEFT JOIN life_employee e ON a.actor_id=e.id"
                + (AdminPermission.platform(employee) ? "" : " AND e.permission_mask<>32") + " WHERE 1=1";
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
        long total = db.queryForObject("SELECT COUNT(*)" + sql, Long.class, args.toArray());
        args.add(pageSize);
        args.add(pagination.offset());
        var rows = db.queryForList("SELECT a.id,a.merchant_id AS shopId,a.actor_id AS actorId,e.username,"
                + "a.action,CAST(a.target_id AS CHAR) AS targetId,a.detail,"
                + "DATE_FORMAT(a.occurred_at,'%Y-%m-%d %H:%i:%s') AS occurredAt"
                + sql + " ORDER BY a.occurred_at DESC,a.id DESC LIMIT ? OFFSET ?", args.toArray());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(new PageResult(total, rows)));
    }
}
