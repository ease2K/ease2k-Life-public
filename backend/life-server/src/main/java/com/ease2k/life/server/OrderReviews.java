package com.ease2k.life.server;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.server.constant.OrderReviewMessageConstant;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.server.exception.OrderReviewException;
import com.ease2k.life.common.page.PageRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 外卖库独立维护已购评价。公开查询只投影评价内容，不返回订单、顾客或员工标识。
 */
@Service
@RequiredArgsConstructor
public class OrderReviews {
    private final JdbcTemplate db;
    private static final String FIELDS = """
            r.rating, r.content, DATE_FORMAT(r.created_at,'%Y-%m-%d %H:%i') AS createdAt,
            r.reply, DATE_FORMAT(r.replied_at,'%Y-%m-%d %H:%i') AS repliedAt
            """;
    private static final String ELIGIBLE = """
            o.id=? AND o.merchant_id=? AND o.user_id=? AND o.status=5 AND o.pay_status=1
            """;

    /**
     * 顾客只提交星级与评价内容。按原始数值校验，禁止小数星级被截断。
     * @param rating 一至五星
     * @param content 评价正文
     */
    public record Submission(BigDecimal rating, String content) {}

    /**
     * 未评价时返回空对象，和订单无权访问区分。
     * @param id 订单主键
     * @return 本人订单评价及回复
     * @throws OrderReviewException 订单不可评价
     */
    public Map<String, Object> mine(long id) {
        var rows = db.queryForList("SELECT " + FIELDS + """
                FROM life_orders o LEFT JOIN life_order_review r
                ON r.order_id=o.id AND r.merchant_id=o.merchant_id WHERE
                """ + ELIGIBLE, id, MerchantScope.current(), BaseContext.requireCurrentId());
        if (rows.isEmpty()) throw new OrderReviewException(OrderReviewMessageConstant.INELIGIBLE);
        var row = rows.getFirst();
        return row.get("rating") == null ? Map.of() : Map.of("review", row);
    }

    /**
     * 同一条语句核实门店、本人、已完成和已支付。并发请求由订单主键去重。
     * @param id 订单主键
     * @param input 评价内容
     * @return 刚发布的评价
     * @throws OrderReviewException 参数无效、无权评价或重复评价
     */
    @Transactional(transactionManager = "transactionManager")
    public Object publish(long id, Submission input) {
        var rating = input.rating();
        if (rating == null || rating.stripTrailingZeros().scale() > 0
                || rating.compareTo(BigDecimal.ONE) < 0 || rating.compareTo(BigDecimal.valueOf(5)) > 0) {
            throw new OrderReviewException(OrderReviewMessageConstant.RATING);
        }
        try {
            int rows = db.update("""
                    INSERT INTO life_order_review(order_id,merchant_id,rating,content,created_at)
                    SELECT o.id,o.merchant_id,?,?,UTC_TIMESTAMP(3)+INTERVAL 8 HOUR FROM life_orders o WHERE
                    """ + ELIGIBLE, rating.intValueExact(), text(input.content()), id, MerchantScope.current(),
                    BaseContext.requireCurrentId());
            if (rows != 1) throw new OrderReviewException(OrderReviewMessageConstant.INELIGIBLE);
        } catch (DuplicateKeyException duplicate) {
            throw new OrderReviewException(OrderReviewMessageConstant.DUPLICATE);
        }
        return mine(id).get("review");
    }

    /**
     * 仅本店有处理权限的员工可首次回复，后续请求不能改写原回复。
     * @param id 订单主键
     * @param reply 回复正文
     * @throws OrderReviewException 正文无效、跨店或已经回复
     */
    public void reply(long id, String reply) {
        if (db.update("""
                UPDATE life_order_review SET reply=?, replied_at=UTC_TIMESTAMP(3)+INTERVAL 8 HOUR, replied_by=?
                WHERE order_id=? AND merchant_id=? AND reply IS NULL
                """, text(reply), BaseContext.requireCurrentId(), id, MerchantScope.current()) != 1) {
            throw new OrderReviewException(OrderReviewMessageConstant.REPLY);
        }
    }

    /**
     * 按 Unicode 字符数限制正文，拒绝空白和控制字符。
     * @param raw 输入文字
     * @return 去除首尾空白后的内容
     * @throws OrderReviewException 正文为空、过长或存在非法字符
     */
    private String text(String raw) {
        String value = raw == null ? "" : raw.strip();
        if (value.codePointCount(0, value.length()) > 300
                || value.codePoints().noneMatch(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c)
                    && Character.getType(c) != Character.FORMAT)
                || value.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t')) {
            throw new OrderReviewException(OrderReviewMessageConstant.TEXT);
        }
        return value;
    }

    /**
     * 后台仅查询当前店铺，附订单编号用于跟进和回复。
     * @param page 分页参数
     * @return 本店评价列表
     * @throws OrderReviewException 分页超出范围
     */
    @Transactional(transactionManager = "transactionManager", readOnly = true)
    public Map<String, Object> merchant(PageRequest page) {
        return list(MerchantScope.current(), page, true);
    }

    /**
     * 匿名查询已开通门店的评价，评分与原探店分数分开统计。
     * @param shop 点评商铺编号
     * @param page 页码
     * @return 匿名评价及本店平均星级
     */
    @Transactional(transactionManager = "transactionManager", readOnly = true)
    public Map<String, Object> publicPage(long shop, int page) {
        return list(shop, new PageRequest(Math.max(1, page), 5), false);
    }

    /**
     * 汇总和明细使用同一事务快照，同一毫秒内用订单主键稳定排序。
     * @param shop 门店编号
     * @param page 分页条件
     * @param internal 是否在商家后台展示订单号
     * @return 总数、均分和当前页
     * @throws OrderReviewException 分页参数不合法
     */
    private Map<String, Object> list(long shop, PageRequest page, boolean internal) {
        if (!page.isValid(50)) throw new OrderReviewException(OrderReviewMessageConstant.PAGE);
        String scope = " FROM life_order_review r WHERE r.merchant_id=?"
                + (internal ? "" : " AND EXISTS (SELECT 1 FROM life_merchant m WHERE m.shop_id=r.merchant_id AND m.enabled=1)");
        var summary = db.queryForMap("SELECT COUNT(*) AS total, COALESCE(ROUND(AVG(r.rating),1),0) AS average"
                + scope, shop);
        String extra = internal ? ", CAST(r.order_id AS CHAR) AS orderId,"
                + " (SELECT o.number FROM life_orders o WHERE o.id=r.order_id AND o.merchant_id=r.merchant_id) AS number" : "";
        List<Map<String, Object>> records = db.queryForList("SELECT " + FIELDS + extra + scope
                + " ORDER BY r.created_at DESC,r.order_id DESC LIMIT ? OFFSET ?", shop, page.size(), page.offset());
        return Map.of("total", Objects.requireNonNull(summary.get("total")), "average", Objects.requireNonNull(summary.get("average")), "records", records);
    }
}
