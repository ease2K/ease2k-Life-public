package com.ease2k.life.takeout.interceptor;

import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.RequiresAdminPermission;
import com.ease2k.life.takeout.constant.JwtClaimsConstant;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.entity.Employee;
import com.ease2k.life.takeout.exception.AdminAccessForbiddenException;
import com.ease2k.life.takeout.properties.JwtProperties;
import com.ease2k.life.takeout.service.EmployeeService;
import com.ease2k.life.takeout.utils.JwtUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * jwt令牌校验的拦截器
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class JwtTokenAdminInterceptor implements HandlerInterceptor {

    public static final String EMPLOYEE_ACCESS_ATTRIBUTE = "employeeAccess";

    // 必需依赖由构造器统一注入。
    private final JwtProperties jwtProperties;

    private final EmployeeService employeeService;

    /**
     * 校验登录令牌、账号状态和目标操作权限。
     * @param request 当前请求
     * @param response 认证失败时返回 401
     * @param handler 目标处理器
     * @return 是否允许继续处理
     * @throws AdminAccessForbiddenException 已登录但缺少所需权限
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        //判断当前拦截到的是Controller的方法还是其他资源
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            //当前拦截到的不是动态方法，直接放行
            return true;
        }

        //1、从请求头中获取令牌
        String token = request.getHeader(jwtProperties.getAdminTokenName());

        Long empId;
        String version;
        try {
            Claims claims = JwtUtil.parseJWT(jwtProperties.getAdminSecretKey(), token);
            version = claims.get("credentialVersion", String.class);
            empId = Long.valueOf(String.valueOf(claims.get(JwtClaimsConstant.EMP_ID)));
        } catch (JwtException | IllegalArgumentException ex) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return false;
        }

        Employee employee = employeeService.getEnabledAccess(empId);
        // 独立单店未启用版本字段，Life 旧令牌缺少版本时要求重新登录。
        if (employee == null || (employee.getSessionVersion() != null && !employee.getSessionVersion().equals(version))) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return false;
        }

        RequiresAdminPermission access = handlerMethod.getMethodAnnotation(RequiresAdminPermission.class);
        if (access == null) {
            access = handlerMethod.getBeanType().getAnnotation(RequiresAdminPermission.class);
        }
        // 未声明权限的管理接口默认仅允许门店管理员访问。
        AdminPermission required = access == null ? AdminPermission.ADMIN : access.value();
        // 保留原有管理员操作的错误响应，平台权限由专用枚举控制。
        if (!required.allows(employee)) {
            throw new AdminAccessForbiddenException(required == AdminPermission.ADMIN
                    ? MessageConstant.ADMIN_OPERATION_BUILT_IN_ONLY : MessageConstant.ADMIN_PERMISSION_DENIED);
        }

        // 高频操作仅在调试时记录。
        log.debug("当前员工id：{}", empId);
        request.setAttribute(EMPLOYEE_ACCESS_ATTRIBUTE, employee);
        BaseContext.setCurrentId(empId);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        BaseContext.removeCurrentId();
    }
}
