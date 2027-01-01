package com.ease2k.life.merchant;

import com.ease2k.life.merchant.exception.MerchantRegistrationException;
import com.ease2k.life.merchant.mapper.MerchantRegistrationMapper.Identity;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

import static com.ease2k.life.merchant.constant.MerchantRegistrationMessageConstant.UNAVAILABLE;

/**
 * 点评归属与外卖店长岗位同时匹配才可进入经营后台。两个库只在各自事务内读写。
 */
@Service
@RequiredArgsConstructor
public class MerchantBusinessAccess {
    private final MerchantRegistrationService registrations;
    private final PlatformShopService platform;
    private final MerchantOperations operations;
    private final MerchantLogin login;
    private final JdbcTemplate db;

    /**
     * 固定从认证账号读取归属，拒绝浏览器选择其他门店。
     * @param account 商家编号
     * @return 已审核的门店身份
     * @throws MerchantRegistrationException 无正式归属
     */
    public Identity identity(long account) {
        long shop = registrations.approved(account);
        Identity owner = platform.owners(List.of(shop)).get(shop);
        if (owner == null || owner.account() != account) throw new MerchantRegistrationException(UNAVAILABLE);
        return owner;
    }

    /**
     * 关联状态不随暂时停用改变，停用期间不可签发新会话。
     * @param owner 已核验的店铺归属
     * @return 是否已创建内部店长岗位
     */
    public boolean linked(Identity owner) {
        return !db.queryForList("SELECT id FROM life_employee WHERE merchant_id=? AND username=? AND permission_mask=?",
                Long.class, owner.shop(), owner.principal(), operations.ownerMask()).isEmpty();
    }

    /**
     * 签发经营会话所需的最小身份。
     * @param employee 外卖岗位编号
     * @param version 当前登录版本
     */
    public record Grant(long employee, String version) {}

    /**
     * 先锁门店再锁岗位，和停用、强制下线串行。请求端不能传入员工编号。
     * @param owner 服务端核实的商家
     * @param ip 来源地址
     * @return 岗位及版本
     * @throws MerchantRegistrationException 门店或岗位不可用
     */
    @Transactional("transactionManager")
    public Grant grant(Identity owner, String ip) {
        if (db.queryForList("SELECT shop_id FROM life_merchant WHERE shop_id=? AND enabled=1 FOR SHARE",
                Long.class, owner.shop()).isEmpty()) throw new MerchantRegistrationException(UNAVAILABLE);
        var ids = db.queryForList("""
                SELECT id FROM life_employee WHERE merchant_id=? AND username=? AND permission_mask=? AND status=1
                FOR UPDATE
                """, Long.class, owner.shop(), owner.principal(), operations.ownerMask());
        if (ids.isEmpty()) throw new MerchantRegistrationException(UNAVAILABLE);
        // 仅使用已锁定岗位的主键签发经营令牌。
        long id = Objects.requireNonNull(ids.getFirst());
        return new Grant(id, login.succeeded(id, ip));
    }

    /**
     * 退出商家账号时同时撤销该内部岗位的经营令牌，包括订单推送。
     * @param account 当前商家编号
     */
    @Transactional("transactionManager")
    public void revoke(long account) {
        var ids = db.queryForList("SELECT id FROM life_employee WHERE username=? AND permission_mask=? FOR UPDATE",
                Long.class, "@life:" + account, operations.ownerMask());
        if (!ids.isEmpty()) {
            db.update("UPDATE life_account_security SET revision=revision+1 WHERE employee_id=?", ids.getFirst());
        }
    }
}
