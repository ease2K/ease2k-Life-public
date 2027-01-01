package com.ease2k.life.server;

import com.ease2k.life.merchant.MerchantOperations;

import com.ease2k.life.takeout.authorization.AdminPermission;
import com.ease2k.life.takeout.authorization.EmployeePasswords;
import com.ease2k.life.takeout.authorization.MerchantScope;
import com.ease2k.life.takeout.context.BaseContext;
import com.ease2k.life.takeout.dto.EmployeeDTO;
import com.ease2k.life.takeout.exception.ShopStatusException;
import com.ease2k.life.takeout.service.EmployeeService;
import com.ease2k.life.takeout.service.ShopStatusService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;
import java.time.LocalTime;
import java.time.ZoneId;
import com.ease2k.life.server.mapper.StoreHoursMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.dao.DataAccessException;

/**
 * 外卖依赖由单体装配，商户中心不直接引用员工实体或控制器。
 */
@Component
@RequiredArgsConstructor
public class TakeoutMerchantOperations implements MerchantOperations {
    private final EmployeeService employees;
    private final ShopStatusService status;
    private final StringRedisTemplate redis;
    private final StoreHoursMapper hours;

    /**
     * 读取已认证的操作人。
     * @return 当前员工编号
     */
    @Override
    public Long actor() {
        return BaseContext.getCurrentId();
    }

    /**
     * 读取当前门店。
     * @return 已绑定的门店编号，未绑定时为空
     */
    @Override
    public Long current() {
        return MerchantScope.current();
    }

    /**
     * 获取店长角色位。
     * @return 店长权限掩码
     */
    @Override
    public int ownerMask() {
        return AdminPermission.OWNER_MASK;
    }

    /**
     * 获取平台角色位。
     * @return 平台权限掩码
     */
    @Override
    public int platformMask() {
        return AdminPermission.PLATFORM_MASK;
    }

    /**
     * 排除保留账号。
     * @param username 待开通的账号
     * @return 是否禁止使用
     */
    @Override
    public boolean reserved(String username) {
        return AdminPermission.isAdministrator(username);
    }

    /**
     * 生成仅展示一次的密码。
     * @return 初始密码
     */
    @Override
    public String initialPassword() {
        return EmployeePasswords.generateInitialPassword();
    }

    /**
     * 沿用员工密码存储格式。
     * @param password 初始密码
     * @return 密码摘要
     */
    @Override
    public String hash(String password) {
        return EmployeePasswords.hashPassword(password.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 查询指定门店的实时营业状态。
     * @param id 门店编号
     * @return 营业、打烊或暂时未知
     */
    @Override
    public String business(long id) {
        try {
            return MerchantScope.within(id, status::getStatus) == 1 ? "OPEN" : "CLOSED";
        } catch (ShopStatusException failure) {
            return "UNKNOWN";
        }
    }

    /**
     * 先批量读取手动开关，仅为开启的门店批量查询营业时段。
     * @param ids 本页启用外卖的门店
     * @return 每家店按北京时间判定的营业状态
     */
    @Override
    public Map<Long, String> businesses(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        // 与 ShopStatusService 兼容，首店沿用历史无后缀键。
        var keys = ids.stream().map(id -> id == 25L ? "shop:status" : "shop:status:" + id).toList();
        List<String> switches;
        try {
            switches = redis.opsForValue().multiGet(keys);
        } catch (DataAccessException unavailable) {
            return MerchantOperations.super.businesses(ids);
        }
        var result = new HashMap<Long, String>();
        var open = new ArrayList<Long>();
        for (int i = 0; i < ids.size(); i++) {
            Long id = ids.get(i);
            String value = switches == null || i >= switches.size() ? null : switches.get(i);
            if ("1".equals(value)) open.add(id);
            else result.put(id, "0".equals(value) ? "CLOSED" : business(id));
        }
        if (open.isEmpty()) return result;
        // 未设置时段的门店默认全天营业，与下单判断一致。
        open.forEach(id -> result.put(id, "OPEN"));
        var now = LocalTime.now(ZoneId.of("Asia/Shanghai"));
        for (var rule : hours.latest(open)) {
            if (!StoreSettings.decode(rule.version(), rule.detail()).includes(now)) {
                result.put(rule.shop(), "CLOSED");
            }
        }
        return result;
    }

    /**
     * 先绑定门店再获取事务连接，结束后恢复原门店。
     * @param id 门店编号
     * @param action 门店操作
     * @param <T> 操作结果类型
     * @return 操作结果
     */
    @Override
    public <T> T within(long id, Supplier<T> action) {
        return MerchantScope.within(id, action);
    }

    /**
     * 在开通事务内按原员工规则创建店长。
     * @param username 店长账号
     * @return 仅本次展示的初始密码
     */
    @Override
    public String createOwner(String username) {
        EmployeeDTO manager = new EmployeeDTO();
        manager.setUsername(username);
        manager.setName("门店负责人");
        manager.setPhone("00000000000");
        manager.setSex("0");
        manager.setIdNumber("000000000000000000");
        return employees.save(manager);
    }
}
