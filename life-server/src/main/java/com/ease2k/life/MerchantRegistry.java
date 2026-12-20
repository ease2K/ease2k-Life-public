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
    private final MerchantCatalog catalog;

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
            // 具体控制器和方法只在装配层识别，角色规则由商户中心判断。
            boolean employeeApi = type == EmployeeController.class;
            boolean self = employeeApi && List.of("currentAccess", "editPassword", "logout")
                    .contains(method.getMethod().getName());
            var target = type == PlatformShopController.class ? MerchantAccess.PLATFORM
                    : self ? MerchantAccess.SELF
                    : employeeApi || type == com.ease2k.controller.admin.AuditController.class
                    ? MerchantAccess.SHARED : MerchantAccess.STORE;
            boolean platform = AdminPermission.platform(employee);
            if (!target.allows(platform, employee != null && employee.isMustChange())) {
                response.setStatus(403);
                return false;
            }
            if (platform) return true;
            var assigned = catalog.employeeShop(BaseContext.getCurrentId());
            if (assigned.isEmpty()) {
                response.setStatus(401);
                return false;
            }
            shop = assigned.getAsLong();
        } else if (type.getPackageName().equals("com.ease2k.controller.user")) {
            String selected = request.getParameter("shopId");
            // 未带参数的 H5 请求仍指向原餐厅。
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
        return catalog.enabled(id);
    }
}
