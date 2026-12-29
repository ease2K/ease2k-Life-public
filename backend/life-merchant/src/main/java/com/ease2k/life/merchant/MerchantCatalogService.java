package com.ease2k.life.merchant;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import javax.sql.DataSource;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;

/**
 * 外卖服务开通状态与实时营业状态独立，打烊后仍可查询订单。
 */
@Service
public class MerchantCatalogService {
    private final JdbcTemplate db;
    private final NamedParameterJdbcTemplate review;

    /**
     * 外卖只决定服务资格，名称和地址始终读取 Life 店铺资料。
     * @param db 外卖服务数据库
     * @param source Life 点评数据库
     */
    public MerchantCatalogService(JdbcTemplate db, @Qualifier("dataSource") DataSource source) {
        this.db = db;
        this.review = new NamedParameterJdbcTemplate(source);
    }

    /**
     * 核验商铺是否允许访问外卖业务。
     * @param id 商铺编号
     * @return 外卖服务是否启用
     */
    public boolean enabled(long id) {
        return id > 0 && Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM life_merchant WHERE shop_id=? AND enabled=1)", Boolean.class, id));
    }

    /**
     * 同一条查询核验开通状态和售罄商品，左连接保证没有售罄项时仍能识别有效门店。
     * @param id 商铺编号
     * @return 已开通门店的售罄集合，停用或不存在时返回空 Optional
     */
    public java.util.Optional<java.util.Set<String>> menuStock(long id) {
        if (id <= 0) return java.util.Optional.empty();
        var rows = db.queryForList("""
                SELECT CONCAT(s.kind,s.product_id)
                FROM life_merchant m LEFT JOIN life_stock s ON s.merchant_id=m.shop_id AND s.available=0
                WHERE m.shop_id=? AND m.enabled=1
                """, String.class, id);
        if (rows.isEmpty()) return java.util.Optional.empty();
        return java.util.Optional.of(rows.getFirst() == null ? java.util.Set.of() : java.util.Set.copyOf(rows));
    }

    /**
     * 决定个人中心是否显示查单入口。
     * @return 是否存在已开通的门店
     */
    public boolean anyEnabled() {
        return Boolean.TRUE.equals(db.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM life_merchant WHERE enabled=1)", Boolean.class));
    }

    /**
     * 查单目录与营业开关无关。
     * @return 已开通门店的编号和名称
     */
    public List<Map<String, Object>> orderShops() {
        List<Long> ids = db.queryForList("SELECT shop_id FROM life_merchant WHERE enabled=1 ORDER BY shop_id DESC", Long.class);
        if (ids.isEmpty()) return List.of();
        return review.queryForList("SELECT id,name FROM tb_shop WHERE id IN (:ids) ORDER BY id DESC",
                java.util.Map.of("ids", ids));
    }

    /**
     * 管理端只按员工记录确定归属，不接受请求指定门店。
     * @param employee 已认证员工编号
     * @return 启用员工的门店，账号失效时为空
     */
    public OptionalLong employeeShop(Long employee) {
        return db.queryForList("SELECT merchant_id FROM life_employee WHERE id=? AND status=1",
                Long.class, employee).stream().filter(Objects::nonNull).mapToLong(Long::longValue).findFirst();
    }

    /**
     * 读取员工当前门店。
     * @param id 已核验的门店编号
     * @return 门店编号和名称
     */
    public Map<String, Object> summary(long id) {
        return review.queryForMap("SELECT id,name FROM tb_shop WHERE id=:id",
                java.util.Map.of("id", id));
    }

    /**
     * 读取顾客配送页所需的门店资料。
     * @param id 已核验的门店编号
     * @return 门店名称和地址
     */
    public Map<String, Object> delivery(long id) {
        return review.queryForMap("SELECT name,address AS storeAddress FROM tb_shop WHERE id=:id", java.util.Map.of("id", id));
    }
}
