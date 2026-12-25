package com.ease2k.life.server;

import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.server.exception.DispatchException;
import com.ease2k.life.server.mapper.DispatchMapper;
import com.ease2k.life.takeout.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.List;
import java.util.Map;

import static com.ease2k.life.server.constant.DispatchMessageConstant.*;

/**
 * 统一按订单、任务、骑手顺序加锁。订单履约继续通过原服务写入支付校验和消息。
 */
@Service
@RequiredArgsConstructor
public class RiderDispatch {
    private final JdbcTemplate db;
    private final DispatchMapper mapper;
    private final OrderService orders;

    /**
     * 仅店长能设置本店骑手。
     * @param district 单一区县，空串表示不限
     * @param capacity 并发任务上限，零表示移除骑手资格
     */
    public record Profile(String district, Integer capacity) {}

    /**
     * 修改配置前须先清空任务，重新配置后由骑手本人上线。
     * @param employee 员工编号
     * @param input 店长指定的区域和运力
     * @throws DispatchException 账号、参数或当前运力不符合条件
     */
    @Transactional
    public void configure(long employee, Profile input) {
        long shop = MerchantScope.current();
        if (input.capacity() == null || input.district() == null || !input.district().matches("([0-9]{6})?")
                || input.capacity() < 0 || input.capacity() > 10
                || db.queryForList("""
                    SELECT id FROM life_employee WHERE id=? AND merchant_id=? AND permission_mask NOT IN (32,95)
                    AND username!='admin' AND (status=1 OR ?=0) FOR UPDATE
                    """, Long.class, employee, shop, input.capacity()).isEmpty()) throw new DispatchException(PROFILE);
        var active = db.queryForList("SELECT active_count FROM life_rider WHERE employee_id=? AND merchant_id=? FOR UPDATE",
                Integer.class, employee, shop);
        if (!active.isEmpty() && Objects.requireNonNull(active.getFirst()) > 0) throw new DispatchException(BUSY);
        if (input.capacity() == 0) {
            db.update("DELETE FROM life_rider WHERE employee_id=? AND merchant_id=?", employee, shop);
        } else if (active.isEmpty()) {
            db.update("INSERT INTO life_rider(employee_id,merchant_id,district,capacity) VALUES(?,?,?,?)",
                    employee, shop, input.district(), input.capacity());
        } else {
            db.update("UPDATE life_rider SET district=?,capacity=?,online=0 WHERE employee_id=? AND merchant_id=?",
                    input.district(), input.capacity(), employee, shop);
        }
    }

    /**
     * 店长查看本店运力和最近派单记录。
     * @return 门店工作台
     */
    @Transactional(readOnly = true)
    public Map<String, Object> board() {
        long shop = MerchantScope.current();
        return Map.of("staff", mapper.roster(shop), "tasks", mapper.board(shop), "logs",
                db.queryForList("""
                        SELECT order_id AS id,rider_id AS riderId,action,DATE_FORMAT(recorded_at,'%m-%d %H:%i:%s') AS time
                        FROM life_dispatch_log WHERE merchant_id=? ORDER BY recorded_at DESC,revision DESC LIMIT 30
                        """, shop));
    }

    /**
     * 非骑手仅返回空配置，供前端隐藏工作台。
     * @param summary 导航刷新时只取配置，避免传输顾客地址
     * @return 本人配置和未结束任务
     */
    @Transactional(readOnly = true)
    public Map<String, Object> desk(boolean summary) {
        long shop = MerchantScope.current();
        long actor = BaseContext.requireCurrentId();
        var profiles = db.queryForList("SELECT online,district,capacity FROM life_rider WHERE employee_id=? AND merchant_id=?",
                actor, shop);
        if (profiles.isEmpty()) return Map.of();
        return Map.of("profile", profiles.getFirst(), "tasks", summary ? List.of() : mapper.mine(shop, actor));
    }

    /**
     * 只允许本人上下线，下线与派单竞争同一行。
     * @param online 是否接收新任务
     * @throws DispatchException 无资格或仍有任务
     */
    public void availability(boolean online) {
        if (db.update("""
                UPDATE life_rider SET online=? WHERE employee_id=? AND merchant_id=? AND (? OR active_count=0)
                """, online, BaseContext.requireCurrentId(), MerchantScope.current(), online) != 1) {
            throw new DispatchException(BUSY);
        }
    }

    /**
     * 顾客本人查看配送进度。
     * @param id 订单编号
     * @return 当前配送状态及已接单骑手姓名
     * @throws DispatchException 订单不属于本人或尚未接单
     */
    public Map<String, Object> progress(long id) {
        var data = mapper.progress(MerchantScope.current(), BaseContext.requireCurrentId(), id);
        if (data == null) throw new DispatchException(STALE);
        return data;
    }

    /**
     * 任务版本可区分同一骑手再次收到同一订单的情况。
     * @param state 配送状态
     * @param revision 任务版本
     * @param rider 当前骑手
     * @param district 下单区县快照
     * @param due 是否已到重试或超时时间
     */
    private record Task(String state, int revision, Long rider, String district, boolean due) {}

    /**
     * 读取最新状态，避免使用定时扫描或页面中的陈旧快照。
     * @param id 订单编号
     * @return 可操作的任务，不可用时为空
     */
    private Task lock(long id) {
        long shop = MerchantScope.current();
        var status = db.queryForList("""
                SELECT status FROM life_orders WHERE id=? AND merchant_id=? AND pay_status=1 AND status IN (3,4) FOR UPDATE
                """, Integer.class, id, shop);
        if (status.isEmpty()) return null;
        var tasks = db.query("""
                SELECT state,revision,rider_id,district,due_at<=NOW(6) FROM life_delivery_task
                WHERE order_id=? AND merchant_id=? FOR UPDATE
                """, (rs, i) -> new Task(rs.getString(1), rs.getInt(2), rs.getObject(3, Long.class),
                rs.getString(4), rs.getBoolean(5)), id, shop);
        return tasks.isEmpty() ? null : tasks.getFirst();
    }

    /**
     * 任务变化由数据库同步记账，接单窗口两分钟，待派任务十秒后重试。
     * @param id 订单编号
     * @param rider 新骑手，待派时为空
     * @param state 新状态
     * @param action 操作类型
     */
    private void move(long id, Long rider, String state, String action) {
        db.update("""
                UPDATE life_delivery_task SET rider_id=?,state=?,revision=revision+1,last_action=?,
                    due_at=CASE ? WHEN 'OFFERED' THEN NOW(6)+INTERVAL 2 MINUTE
                                  WHEN 'WAITING' THEN NOW(6)+INTERVAL 10 SECOND END
                WHERE order_id=? AND merchant_id=?
                """, rider, state, action, state, id, MerchantScope.current());
    }

    /**
     * 手动派单只允许在取餐前进行，仍需满足区域和运力限制。
     * @param id 订单编号
     * @param revision 页面持有的版本
     * @param target 指定骑手
     * @throws DispatchException 任务过期或目标不可用
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void assign(long id, int revision, long target) {
        var task = lock(id);
        if (task == null || task.revision != revision || !List.of("WAITING", "OFFERED", "ACCEPTED").contains(task.state)) {
            throw new DispatchException(STALE);
        }
        var rider = mapper.candidate(MerchantScope.current(), id, task.district, target, task.rider);
        if (rider == null) throw new DispatchException(UNAVAILABLE);
        move(id, rider, "OFFERED", "MANUAL");
    }

    /**
     * 每次仅处理一个到期任务，扫描重复时由行锁和到期时间共同防重。
     * @param id 订单编号
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void retry(long id) {
        var task = lock(id);
        if (task == null || !task.due) return;
        if (task.state.equals("OFFERED")) move(id, null, "WAITING", "TIMEOUT");
        else if (!task.state.equals("WAITING")) return;
        var rider = mapper.candidate(MerchantScope.current(), id, task.district, null, task.rider);
        if (rider != null) move(id, rider, "OFFERED", "AUTO");
        else db.update("UPDATE life_delivery_task SET due_at=NOW(6)+INTERVAL 30 SECOND WHERE order_id=?", id);
    }

    /**
     * 骑手仅可推进本人的当前任务。取餐和送达复用原订单事务与事件。
     * @param id 订单编号
     * @param revision 任务版本
     * @param action 骑手操作
     * @throws DispatchException 非本人任务、已超时或动作与状态不符
     */
    @Transactional
    public void act(long id, int revision, String action) {
        var task = lock(id);
        if (task == null || task.revision != revision || !BaseContext.requireCurrentId().equals(task.rider) || task.due) {
            throw new DispatchException(STALE);
        }
        switch (task.state + "/" + action) {
            case "OFFERED/ACCEPT" -> move(id, task.rider, "ACCEPTED", action);
            case "OFFERED/REJECT" -> move(id, null, "WAITING", action);
            case "ACCEPTED/PICKUP" -> {
                move(id, task.rider, "PICKED", action);
                orders.adminDeliverOrder(id);
            }
            case "PICKED/DELIVER" -> orders.adminCompleteOrder(id);
            default -> throw new DispatchException(STALE);
        }
    }
}
