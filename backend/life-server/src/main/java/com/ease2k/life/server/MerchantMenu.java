package com.ease2k.life.server;

import com.ease2k.life.common.web.ControllerPackages;
import com.ease2k.life.merchant.MerchantCatalogService;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.result.Result;
import com.ease2k.life.takeout.vo.DeliverySettingsVO;
import com.ease2k.life.takeout.vo.MenuVO;
import lombok.RequiredArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * 在缓存之外组合实时库存和当前门店信息，避免售罄状态污染共享商品对象。
 */
@RestControllerAdvice(basePackages = {ControllerPackages.TAKEOUT + ".user", ControllerPackages.SERVER + ".user"})
@RequiredArgsConstructor
public class MerchantMenu implements ResponseBodyAdvice<Object> {
    // 由门店拦截器写入，禁止把库存状态附加到共享菜单缓存。
    static final String SOLD = MerchantMenu.class.getName() + ".sold";
    private final JdbcTemplate db;
    private final MerchantCatalogService catalog;

    /**
     * 仅处理顾客菜单与配送信息。
     * @param method 返回类型
     * @param converter 序列化器
     * @return 是否处理
     */
    @Override
    public boolean supports(MethodParameter method, Class<? extends HttpMessageConverter<?>> converter) {
        return method.getMethod() != null && switch (method.getMethod().getName()) {
            case "menu", "deliverySettings" -> true;
            default -> false;
        };
    }

    /**
     * 售罄商品从菜单移除，提交时仍须原子扣库存。
     * @param body 原始响应
     * @param method 方法
     * @param media 响应类型
     * @param converter 序列化器
     * @param request 请求
     * @param response 响应
     * @return 当前门店数据
     */
    @Override
    public Object beforeBodyWrite(Object body, MethodParameter method, MediaType media,
            Class<? extends HttpMessageConverter<?>> converter, ServerHttpRequest request, ServerHttpResponse response) {
        if (!(body instanceof Result<?> result)) return body;
        response.getHeaders().setCacheControl("no-store");
        if (result.getData() instanceof DeliverySettingsVO) {
            return Result.success(catalog.delivery(MerchantScope.current()));
        }
        if (result.getData() instanceof MenuVO menu) {
            Object snapshot = request instanceof org.springframework.http.server.ServletServerHttpRequest servlet
                    ? servlet.getServletRequest().getAttribute(SOLD) : null;
            // 非标准 MVC 调用没有请求快照时，仍按绑定门店查询实时库存。
            var sold = snapshot instanceof java.util.Set<?> items ? items : new java.util.HashSet<>(db.queryForList(
                    "SELECT CONCAT(kind,product_id) FROM life_stock WHERE merchant_id=? AND available=0",
                    String.class, MerchantScope.current()));
            return Result.success(new MenuVO(menu.categories(),
                    menu.dishes().stream().filter(d -> !sold.contains("dish" + d.getId())).toList(),
                    menu.setmeals().stream().filter(s -> !sold.contains("setmeal" + s.getId())).toList()));
        }
        return body;
    }
}
