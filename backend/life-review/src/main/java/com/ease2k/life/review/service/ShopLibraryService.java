package com.ease2k.life.review.service;

import com.ease2k.life.merchant.entity.Shop;
import com.ease2k.life.review.exception.ShopLibraryException;
import com.ease2k.life.review.dto.FavoriteShop;
import com.ease2k.life.review.mapper.ShopLibraryMapper.FavoriteGroup;
import org.springframework.dao.DuplicateKeyException;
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
     * 查询个人浏览历史。
     * @param current 从一开始的页码
     * @return 按时间倒序排列的商铺
     * @throws ShopLibraryException 页码非法
     */
    public List<Shop> history(int current) {
        if (current < 1) throw new ShopLibraryException(INVALID_PAGE);
        return records.history(UserHolder.getUser().getId(), (current - 1L) * 10);
    }

    /**
     * 只在本人收藏中筛选，其他账号的分类与不存在的分类均返回空列表。
     * @param current 从一开始的页码
     * @param groupId 空为全部，零为未分类
     * @return 当前页收藏
     * @throws ShopLibraryException 页码非法
     */
    public List<FavoriteShop> favorites(int current, Long groupId) {
        if (current < 1) throw new ShopLibraryException(INVALID_PAGE);
        return records.favorites(UserHolder.getUser().getId(), groupId, (current - 1L) * 10);
    }

    /**
     * 查询本人收藏分类。
     * @return 包含空分类的列表
     */
    public List<FavoriteGroup> groups() {
        return records.groups(UserHolder.getUser().getId());
    }

    /**
     * 新建或重命名收藏分类，重名约束与数据库排序规则一致。
     * @param groupId 新建时为空
     * @param input 用户输入的分类名称
     * @throws ShopLibraryException 名称无效、重复或账号及分类已失效
     */
    @Transactional("reviewTransactionManager")
    public void saveGroup(Long groupId, String input) {
        String name = input == null ? "" : input.strip();
        if (name.isBlank() || name.codePointCount(0, name.length()) > 24
                || name.codePoints().anyMatch(Character::isISOControl)
                || name.equals("全部") || name.equals("未分类")) {
            throw new ShopLibraryException(GROUP_NAME);
        }
        long user = lockUser();
        try {
            if (groupId == null) {
                records.createGroup(user, name);
            } else {
                if (!records.ownsGroup(user, groupId)) throw new ShopLibraryException(GROUP_MISSING);
                records.renameGroup(user, groupId, name);
            }
        } catch (DuplicateKeyException duplicate) {
            throw new ShopLibraryException(GROUP_DUPLICATE);
        }
    }

    /**
     * 仅删除本人分类，收藏由独立关系保存。
     * @param groupId 分类编号
     * @throws ShopLibraryException 账号或分类不存在
     */
    @Transactional("reviewTransactionManager")
    public void deleteGroup(long groupId) {
        if (records.deleteGroup(lockUser(), groupId) == 0) throw new ShopLibraryException(GROUP_MISSING);
    }

    /**
     * 与取消收藏和删除分类共用账号锁，禁止借移动操作隐式收藏。
     * @param shop 商铺编号
     * @param groupId 目标分类，零表示解除归属
     * @throws ShopLibraryException 账号、收藏或目标分类不存在
     */
    @Transactional("reviewTransactionManager")
    public void assign(long shop, long groupId) {
        long user = lockUser();
        if (!records.favorite(user, shop)) throw new ShopLibraryException(FAVORITE_MISSING);
        if (groupId == 0) {
            records.ungroup(user, shop);
        } else {
            if (!records.ownsGroup(user, groupId)) throw new ShopLibraryException(GROUP_MISSING);
            records.assign(user, shop, groupId);
        }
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
