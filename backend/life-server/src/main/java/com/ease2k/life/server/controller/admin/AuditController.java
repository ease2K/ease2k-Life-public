package com.ease2k.life.server.controller.admin;

import com.ease2k.life.merchant.MerchantAuditService;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.entity.Employee;
import com.ease2k.life.takeout.interceptor.JwtTokenAdminInterceptor;
import com.ease2k.life.merchant.exception.AuditException;
import com.ease2k.life.takeout.result.PageResult;
import com.ease2k.life.takeout.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;

/**
 * 平台可跨店核查，店长只能查看本店已提交的操作。
 */
@RestController
@RequestMapping("/admin/audit")
@RequiresAdminPermission(AdminPermission.AUDIT)
@RequiredArgsConstructor
public class AuditController {
    private final MerchantAuditService audit;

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
        var result = audit.list(AdminPermission.platform(employee), shopId, actor, action, from, to, page, pageSize);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Result.success(PageResult.from(result)));
    }
}
