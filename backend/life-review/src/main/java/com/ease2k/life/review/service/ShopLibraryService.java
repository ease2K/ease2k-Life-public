package com.ease2k.life.review.service;

import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.review.exception.ShopLibraryException;
import com.ease2k.life.review.mapper.ShopLibraryMapper;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.ease2k.life.review.constant.ShopLibraryMessageConstant.*;

/**
 * 个人商铺记录使用点评库本地事务，账号只取自登录上下文。
 */
@Service
@RequiredArgsConstructor
public class ShopLibraryService {
    private final ShopLibraryMapper records;

    /**
     * 查询指定商铺的个人状态，不写入访问记录。
     * @param shop 商铺 ID
     * @return 是否已收藏
     */
    public boolean favorite(long shop) {
        return records.favorite(UserHolder.getUser().getId(), shop);
    }

    /**
     * 查询个人列表。
     * @param history 是否为浏览历史
     * @param current 从一开始的页码
     * @return 按时间倒序排列的商铺
     * @throws ShopLibraryException 页码非法
     */
    public List<Shop> list(boolean history, int current) {
        if (current < 1) throw new ShopLibraryException(INVALID_PAGE);
        return records.list(UserHolder.getUser().getId(), history, (current - 1L) * 10);
    }

    /**
     * 新增收藏或记录浏览，历史去重与淘汰在一次事务中完成。
     * @param shop 商铺 ID
     * @param history 是否为浏览记录
     * @throws ShopLibraryException 账号或商铺不存在
     */
    @Transactional("reviewTransactionManager")
    public void add(long shop, boolean history) {
        long user = lockUser();
        if (records.lockShop(shop) == null) throw new ShopLibraryException(SHOP_MISSING);
        if (history) {
            records.visit(user, shop);
            records.trim(user);
        } else {
            records.save(user, shop);
        }
    }

    /**
     * 取消收藏，重复删除视为成功。
     * @param shop 商铺 ID
     * @throws ShopLibraryException 账号不存在
     */
    @Transactional("reviewTransactionManager")
    public void unsave(long shop) {
        records.unsave(lockUser(), shop);
    }

    /**
     * 与浏览写入共用账号锁，清空不影响收藏。
     * @param shop 商铺 ID，空表示清空
     * @throws ShopLibraryException 账号不存在
     */
    @Transactional("reviewTransactionManager")
    public void forget(Long shop) {
        records.forget(lockUser(), shop);
    }

    /**
     * 在点评事务内取得账号锁。
     * @return 登录账号 ID
     * @throws ShopLibraryException 登录账号已被删除
     */
    private long lockUser() {
        long user = UserHolder.getUser().getId();
        if (records.lockUser(user) == null) throw new ShopLibraryException(USER_MISSING);
        return user;
    }
}
