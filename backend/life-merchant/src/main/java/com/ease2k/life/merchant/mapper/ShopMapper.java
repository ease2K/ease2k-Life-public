package com.ease2k.life.merchant.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.life.merchant.entity.Shop;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 商铺数据访问接口
 */
public interface ShopMapper extends BaseMapper<Shop> {

    /**
     * 按主键定位城市内的推荐商铺。
     * @param id 推荐编号
     * @param city 城市，可空
     * @return 匹配的商铺或空
     */
    Shop featured(long id, String city);

    /**
     * 按原编号顺序截取普通商铺。
     * @param id 排除的推荐编号
     * @param city 城市，可空
     * @param offset 普通商铺偏移量
     * @param size 剩余位置数
     * @return 普通商铺列表
     */
    List<Shop> ordinary(long id, String city, long offset, int size);

    /**
     * 串行读取变更前的索引归属，避免并发迁移遗留旧成员
     * @param id 商铺 ID
     * @return 原商铺位置与分类
     */
    @Select("SELECT id, city, type_id, x, y FROM tb_shop WHERE id = #{id} FOR UPDATE")
    Shop lockLocation(long id);

    /**
     * 将原索引归属随商铺事务提交，原城市可包含分隔符。
     * @param payload 商铺编号、原分类与原城市
     */
    @Insert("INSERT INTO review_cache_invalidation(cache_key,token_key) VALUES('shop:geo:pending',#{payload})")
    void enqueueGeo(String payload);

    /**
     * 已提交且尚未完成的地理索引任务。
     * @param id 任务编号
     * @param payload 商铺编号、原分类与原城市
     */
    record GeoChange(long id, String payload) {}

    /**
     * 读取路径只探测首条记录，避免积压时重复加载任务内容。
     * @return 有待同步的任务时返回 1，否则为空
     */
    @Select("SELECT 1 FROM review_cache_invalidation WHERE cache_key='shop:geo:pending' LIMIT 1")
    Integer pendingGeoFlag();

    /**
     * 按提交后可见的任务逐批修复，不用最大编号推断较早事务是否已经完成。
     * @return 最多一批位置变更
     */
    @Select("SELECT id,token_key AS payload FROM review_cache_invalidation WHERE cache_key='shop:geo:pending' ORDER BY id LIMIT 256")
    List<GeoChange> pendingGeo();

    /**
     * 仅清理本批已完成的任务。
     * @param ids 任务编号
     */
    void acknowledgeGeo(List<Long> ids);

    /**
     * 经纬度候选框，跨日界线或高纬时不裁剪经度。
     * @param minX 最小经度，可空
     * @param maxX 最大经度，可空
     * @param minY 最小纬度
     * @param maxY 最大纬度
     */
    record Bounds(Double minX, Double maxX, double minY, double maxY) {
        /**
         * 半径外扩 1%，按纬度最高处的经度跨度取保守边界。
         * @param x 中心经度
         * @param y 中心纬度
         * @param radius 半径（米）
         * @return 包含整个搜索圆的候选框
         */
        public static Bounds around(double x, double y, int radius) {
            double dy = radius * 1.01 / 111_000.0;
            double latitude = Math.abs(y) + dy;
            double dx = dy / Math.cos(Math.toRadians(latitude));
            if (latitude >= 85 || x - dx <= -180 || x + dx >= 180) {
                return new Bounds(null, null, y - dy, y + dy);
            }
            return new Bounds(x - dx, x + dx, y - dy, y + dy);
        }
    }

    /**
     * Redis 不可用时按球面距离分页，距离单位为米
     * @param typeId 分类，零表示全部
     * @param city 城市，空表示不限
     * @param x 经度
     * @param y 纬度
     * @param radius 搜索半径
     * @param offset 跳过条数
     * @param size 页大小
     * @param bounds 搜索圆外接矩形
     * @return 当前页商铺
     */
    List<Shop> nearby(int typeId, String city, double x, double y, int radius, int offset, int size, Bounds bounds);
}
