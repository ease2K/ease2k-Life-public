package com.ease2k.life.review.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.life.review.dto.ScrollResult;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.review.entity.Blog;
import com.ease2k.life.review.exception.BlogException;
import com.ease2k.life.review.mapper.BlogMapper;
import com.ease2k.life.review.mapper.BlogLikeMapper;
import com.ease2k.life.review.mapper.BlogFeedOutboxMapper;
import com.ease2k.life.merchant.service.ShopService;
import com.ease2k.life.user.service.UserDirectory;
import com.ease2k.life.review.service.BlogService;
import com.ease2k.life.review.utils.SystemConstants;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.ease2k.life.review.constant.BlogMessageConstant.*;
import static com.ease2k.life.review.utils.RedisConstants.FEED_KEY;

/**
 * 探店笔记发布、点赞与按时间排序的点赞榜
 */
@Service
@Qualifier("reviewTransactionManager")
@RequiredArgsConstructor
public class BlogServiceImpl extends ServiceImpl<BlogMapper, Blog> implements BlogService {
    // 每个进程至多 512 篇，只复用公开正文，读取不延长一分钟的有效期。
    private final Map<Long, Body> bodies = Collections.synchronizedMap(new LinkedHashMap<>(512, 0.75f, true) {
        /**
         * 写入后淘汰最久未访问的正文。
         * @param eldest 最久未访问的条目
         * @return 是否已超过容量
         */
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Body> eldest) {
            return size() > 512;
        }
    });

    /**
     * 保留不可变文本，避免接口补充的用户信息和点赞状态被其他访客复用。
     * @param title 标题
     * @param images 图片
     * @param content 正文
     * @param updated 数据库更新时间
     * @param created 本地写入时的单调时钟读数（纳秒）
     */
    private record Body(String title, String images, String content, java.time.LocalDateTime updated, long created) {}

    private final BlogLikeMapper likes;
    private final BlogLikeRanking ranking;
    private final BlogFeedOutboxMapper feedOutbox;
    private final ShopService shops;
    private final UserDirectory users;
    private final StringRedisTemplate redis;

    /**
     * 校验表单并隔离客户端传入的作者、计数和主键
     * @param input 提交的笔记
     * @return 新笔记 ID
     * @throws BlogException 内容无效、商户不存在或保存失败
     */
    @Override
    @Transactional("reviewTransactionManager")
    public Long publish(Blog input) {
        String images = input.getImages();
        if (!StringUtils.hasText(input.getTitle()) || input.getTitle().length() > 255
                || !StringUtils.hasText(input.getContent()) || input.getContent().length() > 2048
                || !StringUtils.hasText(images) || images.length() > 2048) {
            throw new BlogException(INVALID);
        }
        String[] paths = images.split(",", -1);
        if (paths.length > 9 || Arrays.stream(paths).anyMatch(String::isBlank)) {
            throw new BlogException(INVALID);
        }
        if (input.getShopId() == null || shops.getById(input.getShopId()) == null) {
            throw new BlogException(SHOP_MISSING);
        }
        Blog blog = new Blog().setUserId(UserHolder.getUser().getId()).setShopId(input.getShopId())
                .setTitle(input.getTitle().strip()).setContent(input.getContent().strip())
                .setImages(images).setHidden(2).setLiked(0).setComments(0);
        if (!save(blog)) throw new BlogException(SAVE_FAILED);
        return blog.getId();
    }

    /**
     * 首次通过审核时记录当前粉丝的投递任务，恢复已隐藏内容时不重复推送。
     * @param id 已通过的笔记编号
     */
    @Override
    @Transactional(transactionManager = "reviewTransactionManager", propagation = Propagation.MANDATORY)
    public void distribute(long id) {
        // 任务与审核共用事务，回滚时既不残留任务，也不会裁剪 Redis 中的历史动态。
        feedOutbox.enqueue(id, System.currentTimeMillis());
    }

    /**
     * 查找笔记，统一处理已删除或无效的笔记 ID
     * @param id 笔记 ID
     * @return 笔记内容
     * @throws BlogException 笔记不存在
     */
    @Override
    public Blog detail(Long id) {
        // 事务内不读写本地快照，避免回滚的内容泄露到其他请求。
        boolean cacheable = !TransactionSynchronizationManager.isActualTransactionActive();
        Body body = cacheable ? bodies.get(id) : null;
        if (body != null && System.nanoTime() - body.created() >= java.util.concurrent.TimeUnit.MINUTES.toNanos(1)) {
            // 并发刷新后只移除本次读到的过期快照。
            bodies.remove(id, body);
            body = null;
        }
        Blog blog = baseMapper.visibleState(id, body == null ? null : body.updated());
        if (blog == null) {
            if (cacheable) bodies.remove(id);
            throw new BlogException(NOT_FOUND);
        }
        // 正文列非空，只有命中同一版本时 SQL 才省略这三列。
        if (body != null && blog.getContent() == null) {
            return blog.setTitle(body.title()).setImages(body.images()).setContent(body.content());
        }
        if (cacheable) {
            bodies.put(id, new Body(blog.getTitle(), blog.getImages(), blog.getContent(), blog.getUpdateTime(), System.nanoTime()));
        }
        return blog;
    }

    /**
     * 匿名请求无需查询，登录后一次读取整页点赞关系
     * @param records 当前页或单篇笔记
     */
    @Override
    public void fillLikes(List<Blog> records) {
        if (records.isEmpty()) return;
        UserDTO user = UserHolder.getUser();
        if (user == null) {
            records.forEach(blog -> blog.setIsLike(false));
            return;
        }
        List<Long> ids = records.stream().map(Blog::getId).toList();
        Set<Long> liked = new HashSet<>(likes.likedBlogIds(ids, user.getId()));
        records.forEach(blog -> blog.setIsLike(liked.contains(blog.getId())));
    }

    /**
     * 按明细影响行数调整历史总数，写入路径不访问缓存
     * @param id 笔记 ID
     * @param liked 目标状态，为空时切换
     * @return 最新点赞状态和总数
     * @throws BlogException 笔记不存在或更新失败
     */
    @Override
    @Transactional(transactionManager = "reviewTransactionManager", isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> like(Long id, Boolean liked) {
        if (id == null || id <= 0) throw new BlogException(NOT_FOUND);
        long user = UserHolder.getUser().getId();
        // 新旧客户端统一按笔记、点赞明细、同步任务的顺序加锁，避免同一唯一键并发替换。
        Integer count = likes.lockCount(id);
        if (count == null) throw new BlogException(NOT_FOUND);

        boolean target = Boolean.TRUE.equals(liked);
        int changed = target ? likes.add(id, user) : likes.remove(id, user);
        if (liked == null && changed == 0) {
            // 旧客户端切换时，未删到明细说明原来未点赞。笔记行锁保护这两次写入。
            target = true;
            changed = likes.add(id, user);
            if (changed != 1) throw new BlogException(SAVE_FAILED);
        }
        if (changed == 1) {
            int delta = target ? 1 : -1;
            if (likes.adjust(id, delta) != 1) throw new BlogException(SAVE_FAILED);
            likes.enqueue(id, UUID.randomUUID().toString());
            count += delta;
        }
        return Map.of("isLike", target, "liked", count);
    }

    /**
     * 按点赞榜的原始顺序返回公开资料，避免数据库批量查询打乱排名
     * @param id 笔记 ID
     * @return 最早点赞且尚未取消的前五位用户
     * @throws BlogException 笔记不存在
     */
    @Override
    public List<UserDTO> firstLikes(Long id) {
        String version = likes.visibleVersion(id);
        if (version == null) throw new BlogException(NOT_FOUND);
        List<Long> ids = ranking.first(id, version);
        if (ids.isEmpty()) return List.of();
        Map<Long, UserDTO> profiles = users.profiles(ids).stream()
                .collect(Collectors.toMap(UserDTO::getId, Function.identity()));
        return ids.stream().map(profiles::get).filter(Objects::nonNull).toList();
    }
    /**
     * 按收件箱时间倒序读取关注动态
     * @param last 上页最早的毫秒时间戳
     * @param offset 此时间戳已读的记录数
     * @return 本页动态和下一页游标
     * @throws BlogException 游标为负数
     */
    @Override
    public ScrollResult<Blog> feed(long last, int offset) {
        if (last < 0 || offset < 0) throw new BlogException(INVALID_CURSOR);
        Long user = UserHolder.getUser().getId();
        int size = SystemConstants.MAX_PAGE_SIZE;
        var page = new ScrollResult<Blog>();
        List<Blog> records = new ArrayList<>(size);
        page.setList(records);
        // 每批多取一条探测下一页。限制扫描次数，避免大量失效记录拖慢单个请求。
        for (int batch = 0; batch < 5; batch++) {
            var entries = redis.opsForZSet().reverseRangeByScoreWithScores(
                    FEED_KEY + user, 0, last, offset, size + 1);
            if (entries == null || entries.isEmpty()) {
                page.setHasMore(false);
                break;
            }
            List<Long> ids = entries.stream().limit(size).map(entry -> Long.valueOf(Objects.requireNonNull(entry.getValue()))).toList();
            Map<Long, Blog> visible = baseMapper.visibleFeed(user, ids).stream()
                    .collect(Collectors.toMap(Blog::getId, Function.identity()));
            int scanned = 0;
            for (var entry : entries) {
                if (scanned == size || records.size() == size) break;
                // 游标跟随已扫描的成员，同分跨页时累计偏移，时间变化后重新计数。
                long time = Objects.requireNonNull(entry.getScore()).longValue();
                offset = time == last ? offset + 1 : 1;
                last = time;
                Blog blog = visible.get(ids.get(scanned++));
                if (blog != null) records.add(blog);
            }
            page.setHasMore(entries.size() > scanned);
            if (!page.isHasMore() || records.size() == size) break;
        }
        page.setMinTime(last);
        page.setOffset(offset);
        return page;
    }
}
