package com.ease2k.life.server;

import com.ease2k.life.common.web.ControllerPackages;
import com.ease2k.life.merchant.MerchantAccess;
import com.ease2k.life.merchant.MerchantCatalogService;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.entity.Employee;
import com.ease2k.life.takeout.interceptor.JwtTokenAdminInterceptor;
import com.ease2k.life.server.controller.admin.PlatformShopController;
import com.ease2k.life.server.controller.admin.PlatformAnalyticsController;
import com.ease2k.life.server.controller.admin.ReviewCatalogController;
import com.ease2k.life.server.controller.admin.ModerationController;
import com.ease2k.life.server.controller.admin.ReviewUserController;
import com.ease2k.life.server.controller.admin.ReviewVoucherController;
import com.ease2k.life.server.controller.admin.PlatformVoucherOrders;
import com.ease2k.life.server.controller.admin.ReviewReportController;
import com.ease2k.life.server.controller.admin.PlatformApplicationController;
import com.ease2k.life.server.controller.admin.PlatformRefundController;
import com.ease2k.life.review.service.TakeoutStatusClient;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.controller.admin.EmployeeController;
import com.ease2k.life.review.service.MerchantDirectory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import com.ease2k.life.takeout.exception.CacheBusyException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 管理端由员工身份决定门店，顾客端只允许选择已开通的商铺。
 */
@Configuration(proxyBeanMethods = false)
public class MerchantRegistry implements WebMvcConfigurer, HandlerInterceptor, MerchantDirectory {
    private static final long LEGACY_SHOP_ID = 25L;
    private final MerchantCatalogService catalog;
    private final long defaultShopId;
    // 等待上一批结束的请求可合并。执行中的查询不再接纳新请求，避免复用停用前的状态。
    private final ConcurrentHashMap<Long, CompletableFuture<Optional<Set<String>>>> pending = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, CompletableFuture<Void>> running = new ConcurrentHashMap<>();

    /**
     * 未指定有效门店时沿用旧版 H5 入口的默认餐厅。
     * @param catalog 商户目录
     * @param shopId 点评配置的默认外卖门店
     */
    public MerchantRegistry(MerchantCatalogService catalog, @Value("${review.takeout.shop-id:0}") long shopId) {
        this.catalog = catalog;
        this.defaultShopId = shopId > 0 ? shopId : LEGACY_SHOP_ID;
    }

    /**
     * 同一门店最多一次在查、一批在等。不同门店独立，不保留已完成的查询结果。
     * @param shop 顾客选择的门店
     * @return 本批查询时门店是否有效及售罄集合
     */
    Optional<Set<String>> menuStock(long shop) {
        var batch = new CompletableFuture<Optional<Set<String>>>();
        var waiting = pending.putIfAbsent(shop, batch);
        if (waiting != null) return await(waiting);

        var done = new CompletableFuture<Void>();
        try {
            // 当前批次仍登记在 pending，只有本线程能接替上一批。超时不会移除上一批的标记。
            var previous = running.get(shop);
            if (previous != null) await(previous);
            running.put(shop, done);
            pending.remove(shop, batch);
            var sold = catalog.menuStock(shop);
            batch.complete(sold);
            return sold;
        } catch (RuntimeException | Error failure) {
            batch.completeExceptionally(failure);
            throw failure;
        } finally {
            pending.remove(shop, batch);
            running.remove(shop, done);
            done.complete(null);
        }
    }

    /**
     * 限制慢查询占用的等待线程，超时或中断时沿用菜单繁忙提示。
     * @param <T> 批次结果类型
     * @param future 本批结果或上一批完成信号
     * @return 批次结果
     * @throws CacheBusyException 等待超过两秒或线程中断
     */
    private <T> T await(CompletableFuture<T> future) {
        try {
            return future.get(2, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CacheBusyException();
        } catch (TimeoutException timeout) {
            throw new CacheBusyException();
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof RuntimeException cause) throw cause;
            if (failure.getCause() instanceof Error error) throw error;
            throw new CacheBusyException();
        }
    }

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
        if (ControllerPackages.ADMIN_ENDPOINTS.contains(type.getPackageName())) {
            if (type == EmployeeController.class && method.getMethod().getName().equals("login")) return true;
            Employee employee = (Employee) request.getAttribute(JwtTokenAdminInterceptor.EMPLOYEE_ACCESS_ATTRIBUTE);
            // 具体控制器和方法只在装配层识别，角色规则由商户中心判断。
            boolean employeeApi = type == EmployeeController.class;
            // 首次改密前仅开放本人资格查询，不放行工作台或任务明细。
            boolean self = type == com.ease2k.life.server.controller.admin.RiderAccessController.class
                    || employeeApi && List.of("currentAccess", "editPassword", "logout")
                    .contains(method.getMethod().getName());
            var target = type == PlatformShopController.class || type == PlatformRefundController.class
                    || type == PlatformApplicationController.class || type == ReviewCatalogController.class
                    || type == ModerationController.class
                    || type == ReviewUserController.class
                    || type == ReviewVoucherController.class || type == PlatformVoucherOrders.class
                    || type == ReviewReportController.class || type == PlatformAnalyticsController.class
                    ? MerchantAccess.PLATFORM
                    : self ? MerchantAccess.SELF
                    : employeeApi || type == com.ease2k.life.server.controller.admin.AuditController.class
                    ? MerchantAccess.SHARED : MerchantAccess.STORE;
            boolean platform = AdminPermission.platform(employee);
            if (!target.allows(platform, employee != null && employee.isMustChange())) {
                response.setStatus(403);
                return false;
            }
            // 平台缓存集中于服务端，退出账号后不允许浏览器复用历史统计。
            if (type == PlatformAnalyticsController.class) response.setHeader("Cache-Control", "no-store");
            if (platform) return true;
            var assigned = catalog.employeeShop(BaseContext.getCurrentId());
            if (assigned.isEmpty()) {
                response.setStatus(401);
                return false;
            }
            shop = assigned.getAsLong();
        } else if (ControllerPackages.CUSTOMER_ENDPOINTS.contains(type.getPackageName())) {
            String selected = request.getParameter("shopId");
            // 仅无参请求使用默认门店，显式非法参数仍拒绝。
            shop = selected == null ? defaultShopId : selected.matches("[1-9][0-9]{0,17}") ? Long.parseLong(selected) : -1;
        } else {
            return true;
        }
        // 仅菜单请求合并查询，售罄集合只能在本次请求内复用。
        if (type == com.ease2k.life.takeout.controller.user.MenuController.class && method.getMethod().getName().equals("menu")) {
            var sold = menuStock(shop);
            if (sold.isEmpty()) {
                response.setStatus(403);
                return false;
            }
            request.setAttribute(MerchantMenu.SOLD, sold.get());
        } else if (!enabled(shop)) {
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
