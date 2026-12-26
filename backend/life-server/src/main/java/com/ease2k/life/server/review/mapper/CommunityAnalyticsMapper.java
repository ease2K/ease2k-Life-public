package com.ease2k.life.server.review.mapper;

import com.ease2k.life.server.analytics.AnalyticsRange;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.session.ResultHandler;
import java.util.List;
import java.util.Map;

/**
 * 点评库平台只读统计。
 */
public interface CommunityAnalyticsMapper {

    /**
     * 注册、内容及有真实流水的到店券事件。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> overview(@Param("r") AnalyticsRange r);

    /**
     * 当前商铺分类。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> categories(@Param("r") AnalyticsRange r);

    /**
     * 当前审核及补偿队列。
     * @return 统计值
     */
    Map<String, Object> todos();

    /**
     * 新增注册及仍然保留的关注。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> users(@Param("r") AnalyticsRange r);

    /**
     * 发帖与评论按作者去重，整段人数不能按日累加。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> active(@Param("r") AnalyticsRange r);

    /**
     * 注册基数和当前账号状态。
     * @param r 统计窗口
     * @return 统计值
     */
    Map<String, Object> userCounts(@Param("r") AnalyticsRange r);

    /**
     * 只取有支付凭证的点评用户编号供内部去重。
     * @param r 统计窗口
     * @param handler 逐行消费库内已去重的身份
     */
    void buyers(@Param("r") AnalyticsRange r, ResultHandler<String> handler);

    /**
     * 按城市及商圈分别聚合。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> regions(@Param("r") AnalyticsRange r);

    /**
     * 同名商圈按城市区分。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> areas(@Param("r") AnalyticsRange r);

    /**
     * 核销按流水日期排名，商铺口碑使用当前目录数据。
     * @param r 统计窗口
     * @param kind 排名指标
     * @param offset 起始偏移
     * @param limit 读取数量
     * @return 聚合行
     */
    List<Map<String, Object>> ranking(@Param("r") AnalyticsRange r, @Param("kind") String kind,
            @Param("offset") int offset, @Param("limit") int limit);

    /**
     * 支付、核销与实际退回按事件发生日统计，申请中不算退款。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> trades(@Param("r") AnalyticsRange r);

    /**
     * 秒杀按受理时间统计新交易，排除迁移旧单。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> created(@Param("r") AnalyticsRange r);

    /**
     * 按创建与支付两批订单跟踪后续状态，不用不同时间段事件量相除。
     * @param r 统计窗口
     * @return 统计值
     */
    Map<String, Object> conversion(@Param("r") AnalyticsRange r);

    /**
     * 互动按留存明细，审核按完成时间，隐藏按操作次数。
     * @param r 统计窗口
     * @return 聚合行
     */
    List<Map<String, Object>> content(@Param("r") AnalyticsRange r);

    /**
     * 仅已处理举报进入平均耗时。
     * @param r 统计窗口
     * @return 统计值
     */
    Map<String, Object> duration(@Param("r") AnalyticsRange r);
}
