package com.ease2k.life.merchant;

import java.util.function.Supplier;
import java.util.List;
import java.util.Map;
import java.util.HashMap;

/**
 * 商户中心调用外卖员工、门店上下文及营业状态的接口。
 */
public interface MerchantOperations {
    /**
     * 读取已认证的操作人。
     * @return 当前员工编号
     */
    Long actor();

    /**
     * 读取当前门店。
     * @return 已绑定的门店编号，未绑定时为空
     */
    Long current();

    /**
     * 获取店长角色位。
     * @return 店长权限掩码
     */
    int ownerMask();

    /**
     * 获取平台角色位。
     * @return 平台权限掩码
     */
    int platformMask();

    /**
     * 排除保留账号。
     * @param username 待开通的账号
     * @return 是否禁止使用
     */
    boolean reserved(String username);

    /**
     * 生成仅展示一次的密码。
     * @return 初始密码
     */
    String initialPassword();

    /**
     * 沿用员工密码存储格式。
     * @param password 初始密码
     * @return 密码摘要
     */
    String hash(String password);

    /**
     * 查询指定门店的实时营业状态。
     * @param id 门店编号
     * @return 营业、打烊或暂时未知
     */
    String business(long id);

    /**
     * 批量读取当前页已启用门店，兼容仅提供单店查询的实现。
     * @param ids 门店编号
     * @return 各门店的实时营业状态
     */
    default Map<Long, String> businesses(List<Long> ids) {
        var result = new HashMap<Long, String>();
        for (long id : ids) result.put(id, business(id));
        return result;
    }

    /**
     * 先绑定门店再获取事务连接，结束后恢复原门店。
     * @param id 门店编号
     * @param action 门店操作
     * @param <T> 操作结果类型
     * @return 操作结果
     */
    <T> T within(long id, Supplier<T> action);

    /**
     * 在开通事务内按原员工规则创建店长。
     * @param username 店长账号
     * @return 仅本次展示的初始密码
     */
    String createOwner(String username);
}
