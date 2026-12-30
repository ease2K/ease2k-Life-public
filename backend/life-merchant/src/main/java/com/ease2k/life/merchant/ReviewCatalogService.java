package com.ease2k.life.merchant;

import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.entity.ShopType;
import com.ease2k.life.merchant.exception.PlatformShopException;
import com.ease2k.life.merchant.mapper.ReviewCatalogMapper;
import com.ease2k.life.merchant.mapper.ShopMapper;
import com.ease2k.life.merchant.mapper.ShopTypeMapper;
import com.ease2k.life.merchant.service.ShopCache;
import com.ease2k.life.merchant.service.ShopGeoService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import static com.ease2k.life.merchant.constant.PlatformShopMessageConstant.*;

/**
 * 平台维护点评目录，不修改外卖门店、历史订单或评价统计。
 */
@Service
@RequiredArgsConstructor
public class ReviewCatalogService {
    // 与迁移和触发器保持一致，含全角空格和不间断空格。
    private static final Pattern NAME_SPACES = Pattern.compile("(?U)^\\s+|\\s+$");
    private final ReviewCatalogMapper catalog;
    private final ShopMapper shops;
    private final ShopTypeMapper types;
    private final ShopGeoService geo;
    private final ShopCache cache;

    /**
     * 商铺分类及使用量。
     * @param id 分类编号
     * @param name 分类名称
     * @param sort 展示顺序
     * @param count 已关联商铺数
     */
    public record Category(long id, String name, Integer sort, long count) {}

    /**
     * 同名商圈按城市分开统计。
     * @param city 城市
     * @param area 商圈
     * @param count 商铺数
     */
    public record Region(String city, String area, long count) {}

    /**
     * 资料快照仅含可编辑字段，避免新评价造成误冲突。
     * @param name 名称
     * @param typeId 分类
     * @param images 逗号分隔的图片
     * @param city 城市
     * @param area 商圈
     * @param address 地址
     * @param x 经度
     * @param y 纬度
     * @param avgPrice 人均元
     * @param openHours 营业时间
     */
    public record Profile(String name, Long typeId, String images, String city, String area, String address,
                          Double x, Double y, Long avgPrice, String openHours) {}

    /**
     * 保存时校验打开表单时的原值，避免同秒修改互相覆盖。
     * @param original 原始快照
     * @param value 新资料
     */
    public record Edit(Profile original, Profile value) {}

    /**
     * 创建分类时无需提供原值。
     * @param original 编辑前分类
     * @param name 分类名称
     * @param sort 展示顺序
     */
    public record TypeEdit(Category original, String name, Integer sort) {}

    /**
     * 整市调整保留商圈，单个商圈可跨城迁移。
     * @param source 原分组及确认的商铺数
     * @param wholeCity 是否迁移整座城市
     * @param city 目标城市
     * @param area 目标商圈
     */
    public record Move(Region source, Boolean wholeCity, String city, String area) {}

    /**
     * 读取数据库当前值，编辑表单不依赖详情缓存。
     * @param id 商铺编号
     * @return 编辑快照
     * @throws PlatformShopException 商铺不存在
     */
    public Profile profile(long id) {
        Shop s = shops.selectById(id);
        if (s == null) throw new PlatformShopException(MISSING);
        return new Profile(s.getName(), s.getTypeId(), s.getImages(), s.getCity(), s.getArea(),
                s.getAddress(), s.getX(), s.getY(), s.getAvgPrice(), s.getOpenHours());
    }

    /**
     * 在 Life 店铺创建时复用平台资料规则，并初始化经营统计字段。
     * @param profile 新店资料
     * @return 新建的 Life 店铺编号
     * @throws PlatformShopException 资料无效、分类不存在或名称已占用
     */
    @Transactional("reviewTransactionManager")
    public long create(Profile profile) {
        Shop shop = checkedShop(profile);
        shop.setSold(0).setComments(0).setScore(0);
        try {
            if (shops.insert(shop) != 1) throw new PlatformShopException(PROFILE);
        } catch (DuplicateKeyException duplicate) {
            throw new PlatformShopException(DUPLICATE_NAME);
        }
        geo.changed(null, shop.getId());
        cache.evictShop(shop.getId());
        return shop.getId();
    }

    /**
     * 在写入申请的同一事务内预占名称，两个并发提交只有一个能成功。
     * @param profile 用户提交的店铺资料
     * @return 已预占名称的规范化资料
     * @throws PlatformShopException 资料无效、分类不存在或名称已占用
     */
    Shop prepare(Profile profile) {
        Shop shop = checkedShop(profile);
        try {
            catalog.reserveName(shop.getName());
        } catch (DuplicateKeyException duplicate) {
            throw new PlatformShopException(DUPLICATE_NAME);
        }
        return shop;
    }

    /**
     * 驳回时释放名称，通过时在同一事务内由正式店铺接管，失败则保留原占用。
     * @param name 锁定的申请快照中的名称
     * @throws PlatformShopException 预占记录已缺失
     */
    void releaseName(String name) {
        if (catalog.releaseName(name) != 1) throw new PlatformShopException(STALE);
        catalog.clearName(name);
    }

    /**
     * 申请与正式建店共用校验，审核期间分类可能已被移除。
     * @param profile 用户提交的资料
     * @return 规范化后的店铺资料
     * @throws PlatformShopException 资料无效或分类不存在
     */
    private Shop checkedShop(Profile profile) {
        validate(profile);
        if (catalog.holdType(profile.typeId()) == null) throw new PlatformShopException(TYPE);
        return shop(profile, null);
    }

    /**
     * 按用户端查询规则统一城市名，保留两字短名。
     * @param input 原始城市名
     * @return 规范化名称
     * @throws PlatformShopException 城市为空或长度超限
     */
    private String cityName(String input) {
        String city = Objects.toString(input, "").strip();
        if (city.length() > 2 && city.endsWith("市")) city = city.substring(0, city.length() - 1).strip();
        if (city.isBlank() || city.length() > 64) throw new PlatformShopException(REGION);
        return city;
    }

    /**
     * 只接受站内绝对路径或有明确主机的加密链接。
     * @param path 单张图片
     * @return 是否可由点评端直接显示
     */
    private boolean validImage(String path) {
        try {
            URI uri = URI.create(path);
            return path.startsWith("/") && !path.startsWith("//")
                    || "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /**
     * 先锁分类再锁商铺，坐标同时满足数据库无符号字段和 Redis GEO 范围。
     * @param id 商铺编号
     * @param edit 编辑前后资料
     * @throws PlatformShopException 快照过期、名称已占用、分类不存在或资料无效
     */
    @Transactional("reviewTransactionManager")
    public void edit(long id, Edit edit) {
        Profile p = edit == null ? null : edit.value();
        validate(p);
        if (catalog.holdType(p.typeId()) == null) throw new PlatformShopException(TYPE);
        Shop before = shops.lockLocation(id);
        if (before == null) throw new PlatformShopException(MISSING);
        if (!profile(id).equals(edit.original())) throw new PlatformShopException(STALE);
        try {
            catalog.updateProfile(shop(p, id));
        } catch (DuplicateKeyException duplicate) {
            throw new PlatformShopException(DUPLICATE_NAME);
        }
        // 两个适配器均在点评事务提交后生效，回滚不污染详情和附近索引。
        geo.changed(before, id);
        cache.evictShop(id);
    }

    /**
     * 校验点评资料字段，统计信息和店铺编号由服务端维护。
     * @param p 待保存的点评资料
     * @throws PlatformShopException 资料格式无效
     */
    private void validate(Profile p) {
        if (p == null || p.name() == null || p.name().length() > 128 || NAME_SPACES.matcher(p.name()).replaceAll("").isBlank()
                || p.address() == null || p.address().isBlank() || p.address().length() > 255
                || p.area() == null || p.area().isBlank() || p.area().length() > 128
                || p.openHours() != null && p.openHours().length() > 32
                || p.avgPrice() != null && (p.avgPrice() < 0 || p.avgPrice() > 100000)
                || (p.x() == null) != (p.y() == null)
                || p.x() != null && (!Double.isFinite(p.x()) || p.x() < 0 || p.x() > 180)
                || p.y() != null && (!Double.isFinite(p.y()) || p.y() < 0 || p.y() > 85.05112878)
                || p.typeId() == null || p.typeId() <= 0) throw new PlatformShopException(PROFILE);
        cityName(p.city());
        // 无照片可以提交，有照片时每项仍须满足路径和总长度约束。
        if (p.images() == null || p.images().isEmpty()) return;
        if (p.images().length() > 1024) throw new PlatformShopException(IMAGE);
        for (String path : p.images().split(",", -1)) {
            if (!validImage(path)) throw new PlatformShopException(IMAGE);
        }
    }

    /**
     * 只映射可维护的 Life 店铺字段，不接受统计数据或服务开通状态。
     * @param p 校验后的店铺资料
     * @param id 既有店铺编号，新建时为空
     * @return 可供点评 Mapper 写入的店铺对象
     */
    private Shop shop(Profile p, Long id) {
        String city = cityName(p.city());
        return new Shop().setId(id).setName(NAME_SPACES.matcher(p.name()).replaceAll("")).setTypeId(p.typeId())
                .setImages(Objects.toString(p.images(), "")).setCity(city).setArea(p.area().strip()).setAddress(p.address().strip())
                // 兼容非空坐标列，双零仅表示未定位，不纳入附近索引。
                .setX(Objects.requireNonNullElse(p.x(), 0d)).setY(Objects.requireNonNullElse(p.y(), 0d))
                .setAvgPrice(p.avgPrice()).setOpenHours(Objects.toString(p.openHours(), "").strip());
    }

    /**
     * 查询分类和引用量。
     * @return 排序后的分类
     */
    public List<Category> categories() {
        return catalog.categories();
    }

    /**
     * 比较原分类内容，引用量变化不阻止更名。
     * @param locked 锁定的分类
     * @param id 目标编号
     * @param original 原值
     * @throws PlatformShopException 分类已修改或删除
     */
    private void verify(List<ShopType> locked, long id, Category original) {
        if (original == null || original.id() != id || locked.stream().noneMatch(t -> t.getId() == id
                && Objects.equals(t.getName(), original.name()) && Objects.equals(t.getSort(), original.sort()))) {
            throw new PlatformShopException(STALE);
        }
    }

    /**
     * 修改时保留分类编号和原图标，关联商铺无需迁移。
     * @param id 分类编号，新增时为空
     * @param edit 新名称与排序
     * @return 分类编号
     * @throws PlatformShopException 分类过期、重名或排序无效
     */
    @Transactional("reviewTransactionManager")
    public long saveType(Long id, TypeEdit edit) {
        String name = Objects.toString(edit.name(), "").strip();
        if (name.isBlank() || name.length() > 32 || edit.sort() == null || edit.sort() < 0) {
            throw new PlatformShopException(TYPE);
        }
        List<ShopType> locked = catalog.lockTypes();
        if (id != null) verify(locked, id, edit.original());
        if (locked.stream().anyMatch(t -> !Objects.equals(t.getId(), id) && name.equalsIgnoreCase(t.getName()))) {
            throw new PlatformShopException(DUPLICATE_TYPE);
        }
        ShopType type = new ShopType().setId(id).setName(name).setSort(edit.sort());
        if (id == null) types.insert(type);
        else types.updateById(type);
        cache.evictTypes();
        return type.getId();
    }

    /**
     * 删除前重新核对引用，不能凭页面上的旧数量判断。
     * @param id 分类编号
     * @param original 删除前的分类
     * @throws PlatformShopException 分类已变化或仍有商铺使用
     */
    @Transactional("reviewTransactionManager")
    public void removeType(long id, Category original) {
        verify(catalog.lockTypes(), id, original);
        if (catalog.usage(id) != null) throw new PlatformShopException(USED);
        types.deleteById(id);
        cache.evictTypes();
    }

    /**
     * 仅统计实际存在的城市和商圈。
     * @return 区域及其商铺数
     */
    public List<Region> regions() {
        return catalog.regions();
    }

    /**
     * 锁定用户确认的整市或单个商圈，只更新归属，不推断坐标和街道地址。
     * @param move 迁移范围与目标
     * @throws PlatformShopException 范围已变化或目标无效
     */
    @Transactional("reviewTransactionManager")
    public void move(Move move) {
        Region from = move.source();
        String city = cityName(move.city());
        String area = Objects.toString(move.area(), "").strip();
        if (from == null || from.city() == null || from.area() == null || move.wholeCity() == null
                || move.wholeCity() && !from.area().isEmpty()
                || !move.wholeCity() && (area.isBlank() || area.length() > 128)
                || city.equals(from.city()) && (move.wholeCity() || area.equals(from.area()))) {
            throw new PlatformShopException(REGION);
        }
        List<Shop> rows = catalog.lockRegion(from.city(), from.area(), move.wholeCity());
        if (rows.isEmpty() || rows.size() != from.count()) throw new PlatformShopException(STALE);
        catalog.moveRegion(rows, move.wholeCity(), city, area);
        for (Shop shop : rows) {
            if (!city.equals(shop.getCity())) geo.changed(shop, shop.getId());
            cache.evictShop(shop.getId());
        }
    }
}
