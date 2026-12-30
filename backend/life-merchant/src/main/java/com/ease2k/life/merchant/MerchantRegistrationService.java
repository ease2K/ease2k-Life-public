package com.ease2k.life.merchant;

import com.ease2k.life.merchant.ReviewCatalogService.Edit;
import com.ease2k.life.merchant.ReviewCatalogService.Profile;
import com.ease2k.life.merchant.exception.MerchantRegistrationException;
import com.ease2k.life.merchant.mapper.MerchantRegistrationMapper;
import com.ease2k.life.merchant.mapper.ShopSubmissionMapper;
import java.util.function.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.ease2k.life.merchant.constant.MerchantRegistrationMessageConstant.*;

/**
 * 独立账号仅管理自己提交并经平台批准的店铺。
 */
@Service
@RequiredArgsConstructor
public class MerchantRegistrationService {
    private final MerchantRegistrationMapper accounts;
    private final ShopSubmissionMapper submissions;
    private final ReviewCatalogService catalog;

    /**
     * 账号唯一性以数据库写入结果为准，密码在事务外完成哈希。
     * @param username 商家账号
     * @param hash 密码摘要
     * @param phone 联系电话
     * @return 新建账号编号
     * @throws MerchantRegistrationException 账号已被占用
     */
    @Transactional("reviewTransactionManager")
    public long register(String username, String hash, String phone) {
        try {
            accounts.register(username, hash, phone);
            return accounts.find(username);
        } catch (DuplicateKeyException taken) {
            throw new MerchantRegistrationException(TAKEN);
        }
    }

    /**
     * 由应用提供密码验证器，账号查询与错误响应留在商家模块。
     * @param username 商家账号
     * @param verify 当前密码与摘要的匹配规则
     * @return 认证通过的账号编号
     * @throws MerchantRegistrationException 账号或密码错误
     */
    public long login(String username, Predicate<String> verify) {
        Long id = accounts.find(username);
        if (id == null || !verify.test(accounts.hash(id))) throw new MerchantRegistrationException(LOGIN);
        return id;
    }

    /**
     * 申请进度与可编辑快照。
     * @param username 商家账号
     * @param phone 联系电话
     * @param state 审核状态，未提交为负一
     * @param reason 审核意见
     * @param shopId 已公开的店铺编号
     * @param profile 最新资料
     */
    public record Workspace(String username, String phone, int state, String reason, Long shopId, Profile profile) {}

    /**
     * 审核通过后读取公开资料，申请阶段使用提交快照。
     * @param account 已认证商家
     * @return 商家工作区
     */
    @Transactional(value = "reviewTransactionManager", readOnly = true)
    public Workspace workspace(long account) {
        var row = accounts.current(account);
        Profile profile = row.shopId() != null ? catalog.profile(row.shopId())
                : row.id() == null ? null : submissions.profile(row.id());
        return new Workspace(row.username(), row.phone(), row.state(), row.reason(), row.shopId(), profile);
    }

    /**
     * 仅允许首次申请或驳回后重提，预占名称与申请同事务提交。
     * @param account 已认证商家
     * @param profile 申请资料
     * @throws MerchantRegistrationException 申请待审或已经通过
     */
    @Transactional("reviewTransactionManager")
    public void submit(long account, Profile profile) {
        accounts.lock(account);
        int state = accounts.current(account).state();
        if (state != -1 && state != 3) throw new MerchantRegistrationException(STATE);
        submissions.submitMerchant(account, catalog.prepare(profile));
    }

    /**
     * 店铺编号只取自当前商家已通过的申请。
     * @param account 已认证商家
     * @return 已通过的店铺编号
     * @throws MerchantRegistrationException 店铺尚未通过审核
     */
    public long approved(long account) {
        var row = accounts.current(account);
        if (row.state() != 0 || row.shopId() == null) throw new MerchantRegistrationException(REQUIRED);
        return row.shopId();
    }

    /**
     * 沿用平台目录的快照校验及缓存失效。
     * @param account 已认证商家
     * @param edit 原资料与修改值
     */
    @Transactional("reviewTransactionManager")
    public void edit(long account, Edit edit) {
        catalog.edit(approved(account), edit);
    }
}
