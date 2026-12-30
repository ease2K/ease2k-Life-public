package com.ease2k.life.merchant;

import com.ease2k.life.merchant.exception.MerchantLifeShopException;
import com.ease2k.life.merchant.exception.PlatformShopException;
import com.ease2k.life.merchant.mapper.ShopTypeMapper;
import com.ease2k.life.merchant.ReviewCatalogService.Profile;
import com.ease2k.life.merchant.ReviewCatalogService.Edit;
import com.ease2k.life.merchant.ReviewCatalogService.Category;
import com.ease2k.life.merchant.mapper.ShopSubmissionMapper;
import com.ease2k.life.merchant.constant.PlatformShopMessageConstant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.ease2k.life.merchant.constant.MerchantLifeShopMessageConstant.NOT_OWNED;

/**
 * Life 用户持有基础店铺资料，Takeout 服务开通由独立审核流程处理。
 */
@Service
@RequiredArgsConstructor
public class MerchantLifeShopService {
    private final ShopSubmissionMapper submissions;
    private final ReviewCatalogService catalog;
    private final ShopTypeMapper types;

    /**
     * 商户后台店铺列表，不混入 Takeout 开通状态。
     * @param user Life 用户编号
     * @return 当前用户持有的 Life 店铺摘要
     */
    public List<OwnedShop> list(long user) {
        return submissions.mine(user);
    }

    /**
     * Life 店铺摘要供商家列表展示。
     * @param id 已通过时为店铺编号，否则为申请编号
     * @param name 店铺名称
     * @param city 城市
     * @param area 商圈
     * @param address 地址
     * @param state 0 已通过，2 待审，3 驳回
     * @param reason 驳回原因
     */
    public record OwnedShop(long id, String name, String city, String area, String address, int state, String reason) {}

    /**
     * 返回 Life 目录的可选分类。
     * @return 店铺分类
     */
    public List<Category> categories() {
        return types.selectList(null).stream().map(type -> new Category(type.getId(), type.getName(),
                type.getSort(), 0)).toList();
    }

    /**
     * 先核验归属再读取店铺资料，路径中的编号不会扩大商户权限。
     * @param user 当前 Life 用户编号
     * @param shop 店铺编号
     * @return 编辑快照
     * @throws MerchantLifeShopException 店铺不属于当前用户
     */
    public Profile profile(long user, long shop) {
        requireOwner(user, shop);
        try {
            return catalog.profile(shop);
        } catch (PlatformShopException failure) {
            throw new MerchantLifeShopException(failure.getMessage());
        }
    }

    /**
     * 提交资料只写入申请表，公开目录和附近索引保持不变。
     * @param user 当前用户
     * @param profile 待审资料
     * @return 待审申请摘要
     * @throws MerchantLifeShopException 资料无效或名称已占用
     */
    @Transactional("reviewTransactionManager")
    public OwnedShop create(long user, Profile profile) {
        try {
            var shop = catalog.prepare(profile);
            submissions.submit(user, shop);
            return new OwnedShop(shop.getId(), shop.getName(), shop.getCity(), shop.getArea(), shop.getAddress(), 2, null);
        } catch (PlatformShopException failure) {
            throw new MerchantLifeShopException(failure.getMessage());
        }
    }

    /**
     * 持有申请行锁直至建店、归属和审核日志共同提交。
     * @param id 申请编号
     * @param reject 是否驳回
     * @param reason 审核意见
     * @throws PlatformShopException 申请已处理、名称冲突或资料失效
     */
    @Transactional("reviewTransactionManager")
    public void decide(long id, boolean reject, String reason) {
        Long user = submissions.lockApplicant(id);
        if (user == null) throw new PlatformShopException(PlatformShopMessageConstant.STALE);
        Profile profile = submissions.profile(id);
        catalog.releaseName(profile.name());
        Long shop = null;
        if (!reject) {
            shop = catalog.create(profile);
            // 独立商家账号经申请编号取得归属，只有旧版顾客申请写入顾客关联表。
            if (user > 0) submissions.bind(user, shop);
        }
        if (submissions.finish(id, reject ? 3 : 0, shop, reason) != 1) {
            throw new PlatformShopException(PlatformShopMessageConstant.STALE);
        }
    }

    /**
     * 只更新当前用户持有店铺的 Life 资料，不接受 Takeout 状态字段。
     * @param user 当前 Life 用户编号
     * @param shop 店铺编号
     * @param edit 页面快照及修改后的资料
     * @throws MerchantLifeShopException 店铺不属于当前用户
     */
    @Transactional("reviewTransactionManager")
    public void edit(long user, long shop, Edit edit) {
        requireOwner(user, shop);
        try {
            catalog.edit(shop, edit);
        } catch (PlatformShopException failure) {
            throw new MerchantLifeShopException(failure.getMessage());
        }
    }

    /**
     * 用数据库归属关系核验每次读取和写入。
     * @param user 当前 Life 用户编号
     * @param shop 店铺编号
     * @throws MerchantLifeShopException 店铺不属于当前用户
     */
    private void requireOwner(long user, long shop) {
        if (user <= 0 || shop <= 0 || !submissions.owns(user, shop)) {
            throw new MerchantLifeShopException(NOT_OWNED);
        }
    }
}
