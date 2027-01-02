package com.ease2k.life.review.controller;

import org.springframework.util.StringUtils;
import com.ease2k.life.common.page.PageRequest;
import com.ease2k.life.review.dto.Result;
import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.merchant.MerchantLifeShopService;
import com.ease2k.life.merchant.ReviewCatalogService.Profile;
import com.ease2k.life.merchant.ReviewCatalogService.Edit;
import com.ease2k.life.user.utils.UserHolder;
import com.ease2k.life.merchant.service.ShopService;
import com.ease2k.life.merchant.service.ShopGeoService;
import com.ease2k.life.review.utils.SystemConstants;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import com.ease2k.life.review.service.TakeoutService;
import com.ease2k.life.review.service.TakeoutAccess;
import org.springframework.beans.factory.annotation.Autowired;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;

/**
 * 商铺管理
 */
@RestController
@RequestMapping("/shop")
@Tag(name = "商铺相关接口", description = "商铺信息维护与分页查询")
@Slf4j
public class ShopController {

    // 商铺信息维护与查询服务。
    @Resource
    public ShopService shopService;
    @Resource
    private MerchantLifeShopService merchant;
    @Resource
    private ShopGeoService geo;
    @Resource
    private TakeoutService takeoutService;

    // 独立启动时保留原有的无会话跳转。
    @Autowired(required = false)
    private TakeoutAccess access;

    /**
     * 在缓存读取后追加服务状态，保留原有详情字段和层级
     * @param shop 商铺基本信息
     * @param services 已开通服务
     */
    public record Detail(@JsonUnwrapped Shop shop, List<TakeoutService.Entry> services) {}

    /**
     * 查询商铺详情
     * @param id 商铺 ID
     * @return 商铺信息
     */
    @GetMapping("/{id}")
    @Operation(summary = "查询商铺详情", description = "根据商铺 ID 查询商铺详细信息")
    public Result queryShopById(@PathVariable("id") Long id) {
        log.debug("查询商铺详情");
        Shop shop = shopService.queryShopById(id);
        return Result.ok(new Detail(shop, takeoutService.services(shop.getId())));
    }

    /**
     * 允许访客查看营业状态，避免浏览器或代理复用旧结果
     * @param id 商铺 ID
     * @param response 用于禁止缓存
     * @return 外卖营业状态
     */
    @GetMapping("/{id}/takeout/status")
    @Operation(summary = "查询商铺的外卖营业状态")
    public Result takeoutStatus(@PathVariable("id") Long id, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        Shop shop = shopService.queryShopById(id);
        return Result.ok(takeoutService.status(shop.getId()));
    }

    /**
     * 登录后重新确认商铺存在且服务已开通，再创建点餐会话。
     * @param id 商铺 ID
     * @param token 已认证的点评会话
     * @param response 禁止缓存点餐入口
     * @return 对应的顾客端地址
     * @throws com.ease2k.life.merchant.exception.ShopException 商铺不存在、未开通或暂时不能点餐
     */
    @PostMapping("/{id}/takeout")
    @Operation(summary = "进入外卖顾客端")
    public Result takeout(@PathVariable("id") Long id, @RequestHeader("authorization") String token,
                          HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        Shop shop = shopService.queryShopById(id);
        String home = takeoutService.destination(shop.getId());
        return Result.ok(access == null ? home : access.enter(shop.getId(), home, false, token, response));
    }

    /**
     * 旧入口同样提交审核，不能直接写入公开目录。
     * @param shop 商铺信息
     * @return 申请编号
     */
    @PostMapping
    @Operation(summary = "新增商铺", description = "提交商铺资料并返回申请编号")
    public Result saveShop(@RequestBody Shop shop) {
        return Result.ok(merchant.create(UserHolder.getUser().getId(), profile(shop)).id());
    }

    /**
     * 更新商铺信息
     * @param shop 包含商铺 ID 的更新内容
     * @return 操作结果
     */
    @PutMapping
    @Operation(summary = "更新商铺", description = "根据商铺 ID 更新商铺信息")
    public Result updateShop(@RequestBody Shop shop) {
        long user = UserHolder.getUser().getId();
        long id = shop.getId() == null ? 0 : shop.getId();
        Profile original = merchant.profile(user, id);
        // 兼容旧接口的局部更新，同时排除用户传入的统计字段。
        if (shop.getName() == null) shop.setName(original.name());
        if (shop.getCity() == null) shop.setCity(original.city());
        if (shop.getImages() == null) shop.setImages(original.images());
        if (shop.getArea() == null) shop.setArea(original.area());
        if (shop.getAddress() == null) shop.setAddress(original.address());
        if (shop.getTypeId() == null) shop.setTypeId(original.typeId());
        if (shop.getX() == null) shop.setX(original.x());
        if (shop.getY() == null) shop.setY(original.y());
        if (shop.getAvgPrice() == null) shop.setAvgPrice(original.avgPrice());
        if (shop.getOpenHours() == null) shop.setOpenHours(original.openHours());
        merchant.edit(user, id, new Edit(original, profile(shop)));
        return Result.ok();
    }

    /**
     * 仅提取允许商户填写的资料。
     * @param shop 旧版商铺请求
     * @return 待校验的资料
     */
    private Profile profile(Shop shop) {
        return new Profile(shop.getName(), shop.getTypeId(), shop.getImages(), shop.getCity(), shop.getArea(),
                shop.getAddress(), shop.getX(), shop.getY(), shop.getAvgPrice(), shop.getOpenHours());
    }

    /**
     * 统一查询和写入的城市名，保留“沙市”等短名称
     * @param city 原始城市名
     * @return 规范化后的城市名，空白时返回 null
     */
    private String normalizeCity(String city) {
        String value = StringUtils.hasText(city) ? city.strip() : null;
        return value != null && value.length() > 2 && value.endsWith("市")
                ? value.substring(0, value.length() - 1) : value;
    }

    /**
     * 按类型分页查询商铺
     * @param typeId 商铺类型 ID，附近模式下 0 代表全部分类
     * @param city 城市名，留空时不限城市
     * @param current 页码
     * @param x 用户经度
     * @param y 用户纬度
     * @param radius 搜索半径，单位米
     * @return 商铺列表
     */
    @GetMapping("/of/type")
    @Operation(summary = "按类型查询商铺", description = "提供经纬度时按距离查询附近商铺，省略时按 ID 升序分页")
    public Result queryShopByType(
            @RequestParam("typeId") Integer typeId,
            @RequestParam(value = "city", required = false) String city,
            @RequestParam(value = "current", defaultValue = "1") Integer current,
            @RequestParam(required = false) Double x,
            @RequestParam(required = false) Double y,
            @RequestParam(defaultValue = "5000") int radius
    ) {
        if (x != null || y != null) {
            return Result.ok(geo.nearby(typeId, normalizeCity(city), current, x, y, radius));
        }
        String selectedCity = normalizeCity(city);
        List<Shop> records = shopService.query()
                .eq(selectedCity != null, "city", selectedCity)
                .eq("type_id", typeId)
                .orderByAsc("id")
                .last(SystemConstants.pageLimit(current, SystemConstants.DEFAULT_PAGE_SIZE)).list();
        return Result.ok(records);
    }

    /**
     * 按名称分页查询商铺
     * @param name 商铺名称关键词，留空时查询全部商铺
     * @param city 城市名，留空时不限城市
     * @param current 页码
     * @return 商铺列表
     */
    @GetMapping("/of/name")
    @Operation(summary = "按名称查询商铺", description = "按名称关键词和城市分页查询，两个条件均可省略")
    public Result queryShopByName(
            @RequestParam(value = "name", required = false) String name,
            @RequestParam(value = "city", required = false) String city,
            @RequestParam(value = "current", defaultValue = "1") Integer current
    ) {
        log.debug("按名称查询商铺");
        String selectedCity = normalizeCity(city);
        // 仅无关键词的列表需要推荐店置顶，名称搜索不跨库查询外卖开通状态。
        boolean hasName = StringUtils.hasText(name);
        long featured = hasName ? 0 : takeoutService.featuredShopId();
        if (featured > 0) {
            return Result.ok(shopService.recommended(featured, selectedCity,
                    new PageRequest(current, SystemConstants.MAX_PAGE_SIZE)));
        }
        List<Shop> records = shopService.query()
                .eq(selectedCity != null, "city", selectedCity)
                .like(hasName, "name", name)
                .orderByAsc("id")
                .last(SystemConstants.pageLimit(current, SystemConstants.MAX_PAGE_SIZE)).list();
        return Result.ok(records);
    }
}
