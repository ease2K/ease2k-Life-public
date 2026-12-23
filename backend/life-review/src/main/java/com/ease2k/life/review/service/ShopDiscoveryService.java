package com.ease2k.life.review.service;

import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.review.exception.ShopDiscoveryException;
import com.ease2k.life.review.mapper.ShopDiscoveryMapper;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

import static com.ease2k.life.review.constant.ShopDiscoveryMessageConstant.*;

/**
 * 检索使用公开商铺字段，推荐只依据当前点评会话的收藏和浏览。
 */
@Service
@RequiredArgsConstructor
public class ShopDiscoveryService {
    private final ShopDiscoveryMapper mapper;

    /**
     * 只向城市选择器提供已入驻的城市名称。
     * @return 城市名称
     */
    public List<String> cities() {
        return mapper.cities();
    }

    /**
     * 限制关键词数量和长度，避免无界拼接查询条件。
     * @param keyword 输入短语
     * @param city 城市
     * @param typeId 分类编号
     * @param budget 人均预算上限，单位元
     * @param sort 排序代码
     * @param current 从一开始的页码
     * @return 每页最多十家商铺
     * @throws ShopDiscoveryException 关键词或筛选条件超出范围
     */
    public List<Shop> search(String keyword, String city, long typeId, int budget, String sort, int current) {
        if (current < 1 || typeId < 0 || budget < 0 || budget > 100000
                || !List.of("RELEVANCE", "RATING", "SALES", "PRICE").contains(sort)) {
            throw new ShopDiscoveryException(FILTER);
        }
        String phrase = keyword.strip();
        if (phrase.length() > 64) throw new ShopDiscoveryException(KEYWORDS);
        List<String> terms = phrase.isEmpty() ? List.of() : List.of(phrase.split("(?U)\\s+"));
        if (terms.size() > 6) throw new ShopDiscoveryException(KEYWORDS);
        return mapper.search(terms, phrase, normalize(city), typeId, budget, sort, (current - 1L) * 10);
    }

    /**
     * 访客或用户选择通用排序时，不读取个人关系表。
     * @param city 城市
     * @param personal 是否启用个性化
     * @return 推荐商铺
     * @throws ShopDiscoveryException 城市参数过长
     */
    public List<ShopDiscoveryMapper.Pick> recommendations(String city, boolean personal) {
        var user = personal ? UserHolder.getUser() : null;
        return mapper.recommendations(user == null ? null : user.getId(), normalize(city));
    }

    /**
     * 与原商铺查询一致，保留沙市等双字地名。
     * @param city 城市名
     * @return 去除长地名末尾市字的名称，空白表示不限
     * @throws ShopDiscoveryException 城市名超过数据库字段长度
     */
    private String normalize(String city) {
        if (city == null || city.isBlank()) return null;
        String value = city.strip();
        if (value.length() > 2 && value.endsWith("市")) value = value.substring(0, value.length() - 1);
        if (value.length() > 64) throw new ShopDiscoveryException(FILTER);
        return value;
    }
}
