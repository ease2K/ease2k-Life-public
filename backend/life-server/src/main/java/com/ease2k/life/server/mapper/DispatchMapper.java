package com.ease2k.life.server.mapper;

import java.util.List;
import java.util.Map;

/**
 * 骑手与订单均按服务端绑定的门店隔离。
 */
public interface DispatchMapper {
    /**
     * 列出可配置员工与现有运力。
     * @param shop 门店
     * @return 员工及骑手配置
     */
    List<Map<String, Object>> roster(long shop);

    /**
     * 查看本店未结束的配送任务。
     * @param shop 门店
     * @return 订单与任务版本
     */
    List<Map<String, Object>> board(long shop);

    /**
     * 接单后才展示履约所需的地址和联系方式。
     * @param shop 门店
     * @param actor 骑手
     * @return 本人任务
     */
    List<Map<String, Object>> mine(long shop, long actor);

    /**
     * 限本人订单，只展示骑手姓名和进度。
     * @param shop 门店
     * @param user 顾客
     * @param id 订单
     * @return 对外进度
     */
    Map<String, Object> progress(long shop, long user, long id);

    /**
     * 按区域、负载率及上次派单时间选择可用骑手，锁至任务写入。
     * @param shop 门店
     * @param id 订单
     * @param district 下单区县
     * @param target 手动指定骑手，自动时为空
     * @param previous 本轮不再指派的骑手
     * @return 候选员工编号，无可用运力时为空
     */
    Long candidate(long shop, long id, String district, Long target, Long previous);
}
