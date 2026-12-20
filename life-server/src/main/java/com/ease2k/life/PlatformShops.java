package com.ease2k.life;

import com.ease2k.life.common.page.PageRequest;
import com.ease2k.authorization.AdminPermission;
import com.ease2k.authorization.MerchantScope;
import com.ease2k.dto.EmployeeDTO;
import com.ease2k.life.exception.PlatformShopException;
import com.ease2k.result.PageResult;
import com.ease2k.review.entity.Shop;
import com.ease2k.review.mapper.ShopMapper;
import com.ease2k.service.EmployeeService;
import com.ease2k.service.ShopStatusService;
import com.ease2k.exception.ShopStatusException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.ease2k.life.constant.PlatformShopMessageConstant.*;

/**
 * 点评库提供商铺资料，外卖库负责开通状态、员工和订单。
 */
@Service
public class PlatformShops {
    private final JdbcTemplate db;
    private final NamedParameterJdbcTemplate review;
    private final TransactionTemplate transactions;
    private final EmployeeService employees;
    private final ShopMapper shops;
    private final ShopStatusService status;

    /**
     * 两个连接池分别查询，不要求任一数据库用户有跨库访问权限。
     * @param db 外卖查询
     * @param source 点评连接池
     * @param manager 外卖事务管理器
     * @param employees 账号创建服务
     * @param shops 点评商铺
     * @param status 实时营业状态
     */
    public PlatformShops(JdbcTemplate db, @Qualifier("dataSource") DataSource source,
                         @Qualifier("transactionManager") PlatformTransactionManager manager,
                         EmployeeService employees, ShopMapper shops, ShopStatusService status) {
        this.db = db;
        this.review = new NamedParameterJdbcTemplate(source);
        this.transactions = new TransactionTemplate(manager);
        this.employees = employees;
        this.shops = shops;
        this.status = status;
    }

    /**
     * 仅向平台展示经营所需的商铺信息。
     * @param id 商铺编号
     * @param name 商铺名称
     * @param city 城市
     * @param address 地址
     * @param service 外卖开通状态
     * @param business 营业状态
     */
    public record Row(long id, String name, String city, String address, String service, String business) {}

    /**
     * 先筛选开通状态再分页，避免在当前页过滤导致总数失真。
     * @param keyword 名称、地址或商铺编号
     * @param city 所属城市
     * @param state 全部、未开通、已开通或已停用
     * @param page 页码
     * @param size 每页条数
     * @return 匹配的商铺
     * @throws PlatformShopException 非法筛选条件
     */
    public PageResult list(String keyword, String city, String state, int page, int size) {
        PageRequest pagination = new PageRequest(page, size);
        if (!pagination.isValid(100) || keyword.length() > 128 || city.length() > 64
                || !List.of("ALL", "NEW", "ENABLED", "DISABLED").contains(state)) {
            throw new PlatformShopException(INVALID);
        }
        Map<Long, String> states = new HashMap<>();
        db.query("SELECT shop_id,enabled FROM life_merchant", rs -> {
            states.put(rs.getLong(1), rs.getBoolean(2) ? "ENABLED" : "DISABLED");
        });
        var params = new HashMap<String, Object>();
        params.put("keyword", keyword.strip());
        params.put("city", city.strip());
        params.put("size", size);
        params.put("offset", pagination.offset());
        String where = " FROM tb_shop WHERE (:city='' OR city=:city) AND (:keyword='' OR LOCATE(:keyword,name)>0 "
                + "OR LOCATE(:keyword,address)>0 OR CAST(id AS CHAR)=:keyword)";
        if (!state.equals("ALL")) {
            boolean unopened = state.equals("NEW");
            var ids = states.entrySet().stream().filter(e -> unopened || state.equals(e.getValue()))
                    .map(Map.Entry::getKey).toList();
            if (ids.isEmpty() && !unopened) return new PageResult(0, List.of());
            if (!ids.isEmpty()) {
                params.put("ids", ids);
                where += unopened ? " AND id NOT IN (:ids)" : " AND id IN (:ids)";
            }
        }
        long total = review.queryForObject("SELECT COUNT(*)" + where, params, Long.class);
        var rows = review.query("SELECT id,name,city,address" + where + " ORDER BY id LIMIT :size OFFSET :offset",
                params, (rs, index) -> {
                    long id = rs.getLong("id");
                    String service = states.getOrDefault(id, "NEW");
                    return new Row(id, rs.getString("name"), rs.getString("city"), rs.getString("address"),
                            service, service.equals("ENABLED") ? business(id) : null);
                });
        return new PageResult(total, rows);
    }

    /**
     * 营业状态故障不能把商铺误标为打烊。
     * @param id 商铺编号
     * @return 当前营业状态
     */
    private String business(long id) {
        try {
            return MerchantScope.within(id, status::getStatus) == 1 ? "OPEN" : "CLOSED";
        } catch (ShopStatusException failure) {
            return "UNKNOWN";
        }
    }

    /**
     * 先验证真实商铺，随后在同一外卖事务创建门店及店长。重复提交由唯一键仲裁。
     * @param id 点评编号
     * @param username 新店长账号
     * @return 仅在本次成功响应中展示的初始密码
     * @throws PlatformShopException 商铺不存在、账号不合法或已开通
     */
    public String activate(long id, String username) {
        if (username == null || !username.matches("[A-Za-z][A-Za-z0-9_]{3,19}")
                || AdminPermission.isAdministrator(username)) throw new PlatformShopException(ACCOUNT);
        Shop shop = shops.selectById(id);
        if (shop == null || shop.getName() == null || shop.getName().isBlank()
                || shop.getAddress() == null || shop.getAddress().isBlank()) throw new PlatformShopException(MISSING);
        try {
            // 在获取事务连接前绑定门店，员工视图和触发器才会写入正确的 merchant_id。
            return MerchantScope.within(id, () -> transactions.execute(tx -> {
                db.update("INSERT INTO life_merchant(shop_id,name,address) VALUES(?,?,?)",
                        id, shop.getName(), shop.getAddress());
                EmployeeDTO manager = new EmployeeDTO();
                manager.setUsername(username);
                manager.setName("门店负责人");
                manager.setPhone("00000000000");
                manager.setSex("0");
                manager.setIdNumber("000000000000000000");
                String password = employees.save(manager);
                if (db.update("UPDATE life_employee SET permission_mask=? WHERE merchant_id=? AND username=?",
                        AdminPermission.OWNER_MASK, id, username) != 1) throw new PlatformShopException(CONFLICT);
                return password;
            }));
        } catch (DuplicateKeyException duplicate) {
            throw new PlatformShopException(CONFLICT);
        }
    }

    /**
     * 锁定商户后检查未完成订单，与下单共享锁配对。停用不删除任何历史数据。
     * @param id 商铺编号
     * @param enabled 目标状态
     * @throws PlatformShopException 过期操作、商铺未开通或存在未完成订单
     */
    public void change(long id, Boolean enabled) {
        if (enabled == null) throw new PlatformShopException(INVALID);
        transactions.executeWithoutResult(tx -> {
            var current = db.queryForList("SELECT enabled FROM life_merchant WHERE shop_id=? FOR UPDATE", Boolean.class, id);
            if (current.isEmpty() || Objects.equals(current.getFirst(), enabled)) throw new PlatformShopException(CHANGED);
            if (!enabled && Boolean.TRUE.equals(db.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM life_orders WHERE merchant_id=? AND status NOT IN (5,6))",
                    Boolean.class, id))) throw new PlatformShopException(ACTIVE_ORDER);
            db.update("UPDATE life_merchant SET enabled=? WHERE shop_id=?", enabled, id);
        });
    }
}
