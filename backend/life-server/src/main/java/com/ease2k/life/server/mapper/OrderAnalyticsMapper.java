package com.ease2k.life.server.mapper;

import com.ease2k.life.server.analytics.AnalyticsRange;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.session.ResultHandler;
import java.util.List;
import java.util.Map;

/**
 * 外卖库平台只读统计。
 */
public interface OrderAnalyticsMapper {

    /**
     * 外卖按原下单日回扣成功退款。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> orders(@Param("r") AnalyticsRange r);

    /**
     * 按通过日统计入驻。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> applications(@Param("r") AnalyticsRange r);

    /**
     * 保留停用门店历史营业额。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> top(@Param("r") AnalyticsRange r);

    /**
     * 当前入驻申请和退款申诉。
     * @return 统计值
     */
    Map<String, Object> todos();

    /**
     * 区分绑定点评账号和外卖独立顾客。
     * @param r 统计窗口
     * @param handler 逐行消费库内已去重的身份
     */
    void buyers(@Param("r") AnalyticsRange r, ResultHandler<String> handler);

    /**
     * 当前已开通及停用门店。
     * @return 统计值
     */
    Map<String, Object> merchantCounts();

    /**
     * 申请按提交日、驳回按审核日分别统计。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> reviews(@Param("r") AnalyticsRange r);

    /**
     * 外卖完成单与净营业额排名。
     * @param r 统计窗口
     * @param kind 排名指标
     * @param offset 起始偏移
     * @param limit 读取数量
     * @return 聚合行
     */
    List<Map<String, Object>> ranking(@Param("r") AnalyticsRange r, @Param("kind") String kind,
            @Param("offset") int offset, @Param("limit") int limit);

    /**
     * 合并多日相同下单小时。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> hours(@Param("r") AnalyticsRange r);
}
