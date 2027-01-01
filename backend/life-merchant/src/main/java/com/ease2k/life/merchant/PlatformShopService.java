package com.ease2k.life.merchant;

import com.ease2k.life.common.page.PageData;
import com.ease2k.life.common.page.PageRequest;
import com.ease2k.life.merchant.exception.PlatformShopException;
import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.mapper.ShopMapper;
import com.ease2k.life.merchant.mapper.MerchantRegistrationMapper;
import com.ease2k.life.merchant.mapper.MerchantRegistrationMapper.Identity;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.ease2k.life.merchant.constant.PlatformShopMessageConstant.*;

/**
 * 点评库提供商铺资料，外卖库负责开通状态、员工和订单。
 */
@Service
public class PlatformShopService {
    private final JdbcTemplate db;
    private final NamedParameterJdbcTemplate review;
    private final TransactionTemplate transactions;
    private final MerchantOperations operations;
    private final ShopMapper shops;
    private final MerchantRegistrationMapper registrations;

    /**
     * 两个连接池分别查询，不要求任一数据库用户有跨库访问权限。
     * @param db 外卖查询
     * @param source 点评连接池
     * @param manager 外卖事务管理器
     * @param operations 外卖业务适配器
     * @param shops 点评商铺
     * @param registrations 独立商家归属
     */
    public PlatformShopService(JdbcTemplate db, @Qualifier("dataSource") DataSource source,
                         @Qualifier("transactionManager") PlatformTransactionManager manager,
                         MerchantOperations operations, ShopMapper shops, MerchantRegistrationMapper registrations) {
        this.registrations = registrations;
        this.db = db;
        this.review = new NamedParameterJdbcTemplate(source);
        this.transactions = new TransactionTemplate(manager);
        this.operations = operations;
        this.shops = shops;
    }

    /**
     * 仅向平台展示经营所需的商铺信息。
     * @param id 商铺编号
     * @param name 商铺名称
     * @param city 城市
     * @param address 地址
     * @param service 外卖开通状态
     * @param business 营业状态
     * @param merchantUsername 通过审核的商家登录名，历史店铺为空
     */
    public record Row(long id, String name, String city, String address, String service, String business, String merchantUsername) {}

    /**
     * 平台只读取门店汇总，不返回顾客和订单明细。
     * @param id 商铺编号
     * @param name 外卖门店名称
     * @param enabled 外卖服务是否启用
     * @param orders 下单总数
     * @param completed 已完成单数
     * @param turnover 已完成订单扣除售后退款后的金额，单位为元
     */
    public record Performance(long id, String name, boolean enabled, long orders, long completed,
                              BigDecimal turnover) {}

    /**
     * 按北京时间的下单日期对比各店，保留停用店的历史业绩和零订单门店。
     * @param days 含今天的自然日数
     * @return 按营业额降序排列的经营数据
     * @throws PlatformShopException 不支持的统计周期
     */
    public List<Performance> performance(int days) {
        if (days != 1 && days != 7 && days != 30) {
            throw new PlatformShopException(INVALID);
        }
        LocalDate end = LocalDate.now(ZoneId.of("Asia/Shanghai")).plusDays(1);
        // 时间条件留在左连接中。与门店报表一致，按原订单日扣除已批准退款，完成单量不变。
        var rows = db.query("""
                SELECT m.shop_id, m.enabled, COUNT(o.id) AS total,
                       COUNT(CASE WHEN o.status=5 THEN 1 END) AS completed,
                       COALESCE(SUM(CASE WHEN o.status=5 THEN o.amount-COALESCE(r.amount,0) END),0) AS turnover
                FROM life_merchant m LEFT JOIN life_orders o ON o.merchant_id=m.shop_id
                    AND o.order_time>=? AND o.order_time<?
                LEFT JOIN life_order_refund r ON r.order_id=o.id AND r.merchant_id=m.shop_id AND r.state='REFUNDED'
                GROUP BY m.shop_id, m.enabled
                ORDER BY turnover DESC, completed DESC, m.shop_id
                """, (rs, index) -> new Performance(rs.getLong("shop_id"), "",
                rs.getBoolean("enabled"), rs.getLong("total"), rs.getLong("completed"),
                rs.getBigDecimal("turnover")), end.minusDays(days).atStartOfDay(), end.atStartOfDay());
        if (rows.isEmpty()) return rows;
        var names = review.query("SELECT id,name FROM tb_shop WHERE id IN (:ids)",
                Map.of("ids", rows.stream().map(Performance::id).toList()), (rs, index) ->
                        Map.entry(rs.getLong("id"), rs.getString("name"))).stream()
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        return rows.stream().map(row -> new Performance(row.id(), names.getOrDefault(row.id(), ""),
                row.enabled(), row.orders(), row.completed(), row.turnover())).toList();
    }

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
    public PageData<Row> list(String keyword, String city, String state, int page, int size) {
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
            if (ids.isEmpty() && !unopened) return new PageData<>(0, List.of());
            if (!ids.isEmpty()) {
                params.put("ids", ids);
                where += unopened ? " AND id NOT IN (:ids)" : " AND id IN (:ids)";
            }
        }
        long total = Objects.requireNonNull(review.queryForObject("SELECT COUNT(*)" + where, params, Long.class));
        var rows = review.query("SELECT id,name,city,address" + where + " ORDER BY id LIMIT :size OFFSET :offset",
                params, (rs, index) -> {
                    long id = rs.getLong("id");
                    String service = states.getOrDefault(id, "NEW");
                    return new Row(id, rs.getString("name"), rs.getString("city"), rs.getString("address"),
                            service, null, null);
                });
        // 先关闭点评结果集，再批量访问 Redis 与外卖库，避免跨池持有连接。
        var enabled = rows.stream().filter(row -> "ENABLED".equals(row.service())).map(Row::id).toList();
        var business = operations.businesses(enabled);
        var identities = owners(rows.stream().map(Row::id).toList());
        return new PageData<>(total, rows.stream().map(row -> {
            Identity owner = identities.get(row.id());
            return new Row(row.id(), row.name(), row.city(), row.address(), row.service(),
                    business.get(row.id()), owner == null ? null : owner.username());
        }).toList());
    }

    /**
     * 目录和审核队列仅查当前页，避免逐店查询。
     * @param ids 店铺编号
     * @return 按店铺编号索引的已批准商家
     */
    Map<Long, Identity> owners(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return registrations.owners(ids).stream().collect(java.util.stream.Collectors.toMap(Identity::shop, v -> v));
    }

    /**
     * 先验证真实商铺，随后在同一外卖事务创建门店及店长。重复提交由唯一键仲裁。
     * @param id 点评编号
     * @param username 新店长账号
     * @return 历史门店展示一次初始密码，独立商家沿用注册凭据
     * @throws PlatformShopException 商铺不存在、账号不合法或已开通
     */
    public String activate(long id, String username) {
        return activate(id, username, shop -> {});
    }

    /**
     * 门店写入后在同一事务中核对申请，审核失败或店长创建失败会撤销全部写入。
     * @param id 点评商铺编号
     * @param username 店长账号
     * @param review 使用本次开通的商铺快照记录审核结果
     * @return 仅历史门店返回一次性初始密码
     * @throws PlatformShopException 商铺、账号不合法或已开通
     */
    String activate(long id, String username, java.util.function.Consumer<Shop> review) {
        Identity owner = owners(List.of(id)).get(id);
        if (owner == null && (username == null || !username.matches("[A-Za-z][A-Za-z0-9_]{3,19}")
                || operations.reserved(username))) throw new PlatformShopException(ACCOUNT);
        Shop shop = shops.selectById(id);
        if (shop == null || shop.getName() == null || shop.getName().isBlank()
                || shop.getAddress() == null || shop.getAddress().isBlank()) throw new PlatformShopException(MISSING);
        // 旧表的密码列不允许为空。只存不可交付的随机摘要，登录入口还会单独拒绝内部岗位。
        String disabledHash = owner == null ? null : operations.hash(operations.initialPassword());
        try {
            // 在获取事务连接前绑定门店，员工视图和触发器才会写入正确的 merchant_id。
            return operations.within(id, () -> transactions.execute(tx -> {
                db.update("INSERT INTO life_merchant(shop_id,name,address) VALUES(?,?,?)",
                        id, shop.getName(), shop.getAddress());
                review.accept(shop);
                // 独立商家已有登录凭据。内部岗位没有可验证的密码，仅可由已审核的本人换取会话。
                if (owner != null) {
                    // 旧库要求员工资料非空，沿用店长占位值，避免复制商家个人资料。
                    db.update("""
                            INSERT INTO life_employee(username,name,password,phone,sex,id_number,
                                                      permission_mask,create_user,update_user,create_time,update_time)
                            VALUES(?,?,?,'00000000000','0','000000000000000000',?,?,?,NOW(),NOW())
                            """, owner.principal(), owner.username(), disabledHash, operations.ownerMask(), operations.actor(), operations.actor());
                    Long employee = db.queryForObject("SELECT id FROM life_employee WHERE merchant_id=? AND username=?",
                            Long.class, id, owner.principal());
                    if (db.update("UPDATE life_account_security SET must_change=0 WHERE employee_id=?", employee) != 1) {
                        throw new PlatformShopException(CONFLICT);
                    }
                    return null;
                }
                String password = operations.createOwner(username);
                if (db.update("UPDATE life_employee SET permission_mask=? WHERE merchant_id=? AND username=?",
                        operations.ownerMask(), id, username) != 1) throw new PlatformShopException(CONFLICT);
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
            // 尚未处理的售后不能随门店停用而失去审核入口。
            if (!enabled && Boolean.TRUE.equals(db.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM life_order_refund WHERE merchant_id=? AND state IN ('PENDING','APPEALED'))",
                    Boolean.class, id))) throw new PlatformShopException(ACTIVE_REFUND);
            db.update("UPDATE life_merchant SET enabled=? WHERE shop_id=?", enabled, id);
        });
    }
}
