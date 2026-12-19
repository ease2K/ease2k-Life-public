package com.ease2k.life;

import com.ease2k.authorization.MerchantScope;
import com.ease2k.authorization.AdminPermission;
import com.ease2k.entity.Employee;
import com.ease2k.interceptor.JwtTokenAdminInterceptor;
import com.ease2k.controller.admin.PlatformShopController;
import com.ease2k.review.service.TakeoutStatusClient;
import com.ease2k.context.BaseContext;
import com.ease2k.controller.admin.EmployeeController;
import com.ease2k.review.service.MerchantDirectory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * 管理端由员工身份决定门店，顾客端只允许选择已开通的商铺。
 */
@Configuration(proxyBeanMethods = false)
@RequiredArgsConstructor
public class MerchantRegistry implements WebMvcConfigurer, HandlerInterceptor, MerchantDirectory {
    private final JdbcTemplate db;

    /**
     * 点评读取状态后恢复原门店。
     * @param id 商铺编号
     * @param reader 营业状态查询
     * @return 当前状态
     */
    @Override
    public TakeoutStatusClient.Status status(long id, java.util.function.Supplier<TakeoutStatusClient.Status> reader) {
        return MerchantScope.within(id, reader);
    }

    /**
     * 即使商户停用，也应清理已创建的超时订单。
     * @return 定时任务门店列表查询
     */
    @org.springframework.context.annotation.Bean
    public java.util.function.Supplier<List<Long>> scheduledMerchants() {
        return () -> db.queryForList("SELECT shop_id FROM life_merchant ORDER BY shop_id", Long.class);
    }

    /**
     * WebSocket 发送前重新确认门店归属。
     * @return 员工和订单的匹配规则
     */
    @org.springframework.context.annotation.Bean
    public java.util.function.BiPredicate<Long, String> orderRecipient() {
        return (employee, order) -> Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM life_employee e JOIN life_orders o USING(merchant_id) "
                + "JOIN life_merchant m ON m.shop_id=e.merchant_id WHERE e.id=? AND o.id=? AND m.enabled=1)",
                Boolean.class, employee, order));
    }

    /**
     * 在原有权限拦截器完成身份校验后确定商铺。
     * @param registry MVC 注册表
     */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/admin/**", "/user/**").order(10);
    }

    /**
     * 门店上下文仅用于外卖控制器，管理员传入的门店选择不会参与鉴权。
     * @param request 当前请求
     * @param response 非法门店拒绝访问
     * @param handler 目标处理器
     * @return 是否放行
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) return true;
        Class<?> type = method.getBeanType();
        long shop;
        if (type.getPackageName().equals("com.ease2k.controller.admin")) {
            if (type == EmployeeController.class && method.getMethod().getName().equals("login")) return true;
            Employee employee = (Employee) request.getAttribute(JwtTokenAdminInterceptor.EMPLOYEE_ACCESS_ATTRIBUTE);
            // 受限会话不能绕过前端直接调用业务接口，包括通用账号权限的营业状态接口。
            if (employee != null && employee.isMustChange() && !(type == EmployeeController.class
                    && List.of("currentAccess", "editPassword", "logout").contains(method.getMethod().getName()))) {
                response.setStatus(403);
                return false;
            }
            // 平台身份只放行平台控制器和本人账号操作，不能借 ACCOUNT 权限访问门店接口。
            if (AdminPermission.platform(employee)) {
                if (type == PlatformShopController.class || type == EmployeeController.class
                        || type == com.ease2k.controller.admin.AuditController.class) return true;
                response.setStatus(403);
                return false;
            }
            if (type == PlatformShopController.class) {
                response.setStatus(403);
                return false;
            }
            List<Long> ids = db.queryForList("SELECT merchant_id FROM life_employee WHERE id=? AND status=1",
                    Long.class, BaseContext.getCurrentId());
            if (ids.isEmpty()) {
                response.setStatus(401);
                return false;
            }
            shop = ids.getFirst();
        } else if (type.getPackageName().equals("com.ease2k.controller.user")) {
            String selected = request.getParameter("shopId");
            // 未带参数的旧版小程序和直接访问 H5 仍指向原餐厅。
            shop = selected == null ? 25L : selected.matches("[1-9][0-9]{0,17}") ? Long.parseLong(selected) : -1;
        } else {
            return true;
        }
        if (!enabled(shop)) {
            response.setStatus(403);
            return false;
        }
        MerchantScope.bind(shop);
        return true;
    }

    /**
     * 即使控制器抛出异常，也不让门店上下文留在工作线程。
     * @param request 当前请求
     * @param response 当前响应
     * @param handler 目标处理器
     * @param ex 业务异常
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        MerchantScope.bind(null);
    }

    /**
     * 核验开通状态，独立于营业时间。
     * @param id 点评商铺编号
     * @return 是否允许访问外卖业务
     */
    @Override
    public boolean enabled(long id) {
        return id > 0 && Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM life_merchant WHERE shop_id=? AND enabled=1)", Boolean.class, id));
    }
}
