package com.ease2k.life.review.service;

import com.ease2k.life.merchant.constant.ShopMessageConstant;
import com.ease2k.life.merchant.exception.ShopException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.List;

/**
 * 外卖接入。开通状态与 Takeout 自己维护的实时营业状态相互独立。
 */
@Service
public class TakeoutService {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private MerchantDirectory directory;
    private final long shopId;
    private final String h5Url;
    private final URI statusUrl;
    private final ShopStatusReader client;

    /**
     * 仅接受配置中的顾客端地址，缺失或非法时关闭点餐入口
     * @param shopId 独立部署的服务商铺 ID，单体中的推荐商铺 ID，非正数表示关闭
     * @param h5Url 外卖顾客端首页
     * @param environment 用于识别生产环境及独立状态接口
     * @param client 外卖状态查询客户端
     */
    public TakeoutService(@Value("${review.takeout.shop-id:0}") long shopId,
                          @Value("${review.takeout.h5-url:}") String h5Url, Environment environment,
                          ShopStatusReader client) {
        this.shopId = shopId;
        this.client = client;
        boolean production = environment.matchesProfiles("prod");
        this.h5Url = valid(h5Url, production) ? h5Url : null;
        String endpoint = environment.getProperty("review.takeout.status-url", "");
        if (endpoint.isBlank() && this.h5Url != null) {
            endpoint = URI.create(h5Url).resolve("/user/shop/status").toString();
        }
        this.statusUrl = valid(endpoint, production) ? URI.create(endpoint) : null;
    }

    /**
     * 只允许 HTTPS 或本机 HTTP，避免将凭据、查询参数或片段带到顾客端
     * @param value 配置中的首页地址
     * @param production 生产环境禁止本地开发地址
     * @return 是否可用
     */
    private static boolean valid(String value, boolean production) {
        try {
            URI uri = URI.create(value);
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null
                    || uri.getFragment() != null || uri.getPort() == 0 || uri.getPort() > 65535) return false;
            boolean local = "127.0.0.1".equals(uri.getHost()) || "localhost".equalsIgnoreCase(uri.getHost())
                    || "[::1]".equals(uri.getHost());
            if (local) return !production && ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()));
            return "https".equals(uri.getScheme());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * 提供推荐列表的优先商铺，未启用时沿用原有排序
     * @return 开通商铺 ID，未开通返回零
     */
    public long featuredShopId() {
        return enabled(shopId) ? shopId : 0;
    }

    /**
     * 订单入口不依赖推荐商铺是否仍在营业或开通。
     * @return 是否已配置合法顾客端地址
     */
    public boolean hasCustomerApp() {
        return h5Url != null;
    }

    /**
     * 详情只展示开通的服务，地址在登录后重新核验
     * @param id 当前商铺 ID
     * @return 已开通服务
     */
    public List<Entry> services(long id) {
        return enabled(id) ? List.of(new Entry("TAKEOUT", true)) : List.of();
    }

    /**
     * 只为开通店铺访问外卖平台，状态不写入商铺详情缓存
     * @param id 商铺 ID
     * @return 即时营业状态或未开通标识
     */
    public TakeoutStatusClient.Status status(long id) {
        if (!enabled(id)) return TakeoutStatusClient.Status.DISABLED;
        if (statusUrl == null) return TakeoutStatusClient.Status.UNKNOWN;
        return directory == null ? client.read(statusUrl) : directory.status(id, () -> client.read(statusUrl));
    }

    /**
     * 返回服务端固定的 H5 地址，不信任客户端提交的目标
     * @param id 请求点餐的商铺 ID
     * @return 外卖顾客端首页
     * @throws ShopException 未开通、休息中或无法确认营业状态
     */
    public String destination(long id) {
        // 页面加载后可能打烊，登录返回和直接调用都必须重新检查。
        return switch (status(id)) {
            case OPEN -> h5Url;
            case CLOSED -> throw new ShopException(ShopMessageConstant.TAKEOUT_CLOSED);
            case UNKNOWN -> throw new ShopException(ShopMessageConstant.TAKEOUT_STATUS_UNKNOWN);
            case DISABLED -> throw new ShopException(ShopMessageConstant.TAKEOUT_UNAVAILABLE);
        };
    }

    /**
     * 打烊期间仍允许查看历史订单，目标地址仅使用已校验的配置。
     * @param id 商铺编号
     * @return 顾客端首页
     * @throws ShopException 外卖服务未启用
     */
    public String accountHome(long id) {
        if (!enabled(id)) throw new ShopException(ShopMessageConstant.TAKEOUT_UNAVAILABLE);
        return h5Url;
    }

    /**
     * 统一展示和进入条件，防止未开通商铺复用单店菜单
     * @param id 商铺 ID
     * @return 当前商铺是否已配置有效入口
     */
    private boolean enabled(long id) {
        return id > 0 && h5Url != null && (directory == null ? id == shopId : directory.enabled(id));
    }

    /**
     * 公开的服务状态
     * @param type 服务类型
     * @param enabled 是否开通
     */
    public record Entry(String type, boolean enabled) {}
}
