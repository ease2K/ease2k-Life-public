package com.ease2k.life.merchant;

import com.ease2k.life.merchant.exception.MerchantLifeShopException;
import com.ease2k.life.merchant.exception.PlatformShopException;
import com.ease2k.life.merchant.mapper.ShopTypeMapper;
import com.ease2k.life.merchant.ReviewCatalogService.Profile;
import com.ease2k.life.merchant.ReviewCatalogService.Edit;
import com.ease2k.life.merchant.ReviewCatalogService.Category;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.ease2k.life.merchant.constant.MerchantLifeShopMessageConstant.NOT_OWNED;

/**
 * Life 用户持有基础店铺资料，Takeout 服务开通由独立审核流程处理。
 */
@Service
public class MerchantLifeShopService {
    private final NamedParameterJdbcTemplate review;
    private final ReviewCatalogService catalog;
    private final ShopTypeMapper types;

    /**
     * 绑定点评库写入和资料服务，避免 Life 归属写进 Takeout 数据库。
     * @param review 点评库 JDBC 模板
     * @param catalog 点评目录维护服务
     * @param types 点评分类 Mapper
     */
    public MerchantLifeShopService(@Qualifier("reviewNamedParameterJdbcTemplate") NamedParameterJdbcTemplate review,
                                   ReviewCatalogService catalog, ShopTypeMapper types) {
        this.review = review;
        this.catalog = catalog;
        this.types = types;
    }

    /**
     * 商户后台店铺列表，不混入 Takeout 开通状态。
     * @param user Life 用户编号
     * @return 当前用户持有的 Life 店铺摘要
     */
    public List<OwnedShop> list(long user) {
        return review.query("SELECT s.id,s.name,s.city,s.area,s.address FROM tb_shop_owner o "
                        + "JOIN tb_shop s ON s.id=o.shop_id WHERE o.user_id=:user ORDER BY s.id DESC",
                java.util.Map.of("user", user), (rs, row) -> new OwnedShop(rs.getLong("id"), rs.getString("name"),
                        rs.getString("city"), rs.getString("area"), rs.getString("address")));
    }

    /**
     * Life 店铺摘要供商家列表展示。
     * @param id 店铺编号
     * @param name 店铺名称
     * @param city 城市
     * @param area 商圈
     * @param address 地址
     */
    public record OwnedShop(long id, String name, String city, String area, String address) {}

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
     * 新建 Life 店铺及其经营者关系，并在点评库一个事务中提交。
     * @param user 当前 Life 用户编号
     * @param profile 店铺资料
     * @return 新建店铺资料
     */
    @Transactional("reviewTransactionManager")
    public OwnedShop create(long user, Profile profile) {
        long id;
        try {
            id = catalog.create(profile);
        } catch (PlatformShopException failure) {
            throw new MerchantLifeShopException(failure.getMessage());
        }
        review.update("INSERT INTO tb_shop_owner(shop_id,user_id) VALUES(:shop,:user)",
                java.util.Map.of("shop", id, "user", user));
        return list(user).stream().filter(row -> row.id() == id).findFirst().orElseThrow();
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
        if (user <= 0 || shop <= 0 || !Boolean.TRUE.equals(review.queryForObject(
                "SELECT EXISTS(SELECT 1 FROM tb_shop_owner WHERE user_id=:user AND shop_id=:shop)",
                java.util.Map.of("user", user, "shop", shop), Boolean.class))) {
            throw new MerchantLifeShopException(NOT_OWNED);
        }
    }
}
