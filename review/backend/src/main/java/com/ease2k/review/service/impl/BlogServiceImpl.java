package com.ease2k.review.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.review.dto.ScrollResult;
import com.ease2k.review.dto.UserDTO;
import com.ease2k.review.entity.Blog;
import com.ease2k.review.entity.User;
import com.ease2k.review.exception.BlogException;
import com.ease2k.review.mapper.BlogMapper;
import com.ease2k.review.mapper.FollowMapper;
import com.ease2k.review.mapper.ShopMapper;
import com.ease2k.review.service.IUserService;
import com.ease2k.review.service.IBlogService;
import com.ease2k.review.utils.SystemConstants;
import com.ease2k.review.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.ease2k.review.constant.BlogMessageConstant.*;
import static com.ease2k.review.utils.RedisConstants.BLOG_LIKED_KEY;
import static com.ease2k.review.utils.RedisConstants.FEED_KEY;

/**
 * 探店笔记发布、点赞与按时间排序的点赞榜
 */
@Service
@Qualifier("reviewTransactionManager")
@RequiredArgsConstructor
public class BlogServiceImpl extends ServiceImpl<BlogMapper, Blog> implements IBlogService {
    private final FollowMapper follows;
    private final ShopMapper shops;
    private final IUserService users;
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
        if (input.getShopId() == null || shops.selectById(input.getShopId()) == null) {
            throw new BlogException(SHOP_MISSING);
        }
        Blog blog = new Blog().setUserId(UserHolder.getUser().getId()).setShopId(input.getShopId())
                .setTitle(input.getTitle().strip()).setContent(input.getContent().strip())
                .setImages(images).setLiked(0).setComments(0);
        if (!save(blog)) throw new BlogException(SAVE_FAILED);
        // 投递失败时回滚笔记。跨存储部分写入的孤立 ID 会在读取时被过滤。
        List<Long> fans = follows.fans(blog.getUserId());
        if (!fans.isEmpty()) {
            long timestamp = System.currentTimeMillis();
            byte[] member = blog.getId().toString().getBytes(StandardCharsets.UTF_8);
            redis.executePipelined((RedisCallback<Object>) connection -> {
                for (Long fan : fans) {
                    byte[] key = (FEED_KEY + fan).getBytes(StandardCharsets.UTF_8);
                    connection.zSetCommands().zAdd(key, timestamp, member);
                }
                return null;
            });
        }
        return blog.getId();
    }

    /**
     * 查找笔记，统一处理已删除或无效的笔记 ID
     * @param id 笔记 ID
     * @return 笔记内容
     * @throws BlogException 笔记不存在
     */
    @Override
    public Blog detail(Long id) {
        Blog blog = getById(id);
        if (blog == null) throw new BlogException(NOT_FOUND);
        return blog;
    }

    /**
     * 匿名请求跳过 Redis，登录后通过管道一次查询整页点赞状态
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
        byte[] member = user.getId().toString().getBytes(StandardCharsets.UTF_8);
        List<Object> scores = redis.executePipelined((RedisCallback<Object>) connection -> {
            for (Blog blog : records) {
                byte[] key = (BLOG_LIKED_KEY + blog.getId()).getBytes(StandardCharsets.UTF_8);
                connection.zSetCommands().zScore(key, member);
            }
            return null;
        });
        for (int i = 0; i < records.size(); i++) {
            records.get(i).setIsLike(scores.get(i) != null);
        }
    }

    /**
     * 在同一笔记的行锁内判断旧状态，避免并发请求重复计数
     * @param id 笔记 ID
     * @param liked 目标状态，为空时切换
     * @return 最新点赞状态和总数
     * @throws BlogException 笔记不存在或更新失败
     */
    @Override
    @Transactional("reviewTransactionManager")
    public Map<String, Object> like(Long id, Boolean liked) {
        Integer count = baseMapper.lockLikes(id);
        if (count == null) throw new BlogException(NOT_FOUND);
        String key = BLOG_LIKED_KEY + id;
        String member = UserHolder.getUser().getId().toString();
        var ranking = redis.opsForZSet();
        boolean previous = ranking.score(key, member) != null;
        boolean target = liked == null ? !previous : liked;
        // 重试相同目标时保留原排名。历史点赞只有总数，不能用有序集合大小覆盖。
        if (previous != target) {
            count = target ? count + 1 : Math.max(0, count - 1);
            if (!lambdaUpdate().eq(Blog::getId, id).set(Blog::getLiked, count).update()) {
                throw new BlogException(SAVE_FAILED);
            }
            // Redis 写入失败时让异常触发数据库回滚。微秒分值减少并发点赞时的同分。
            if (target) {
                Instant now = Instant.now();
                ranking.add(key, member, now.getEpochSecond() * 1_000_000L + now.getNano() / 1000);
            } else {
                ranking.remove(key, member);
            }
        }
        return Map.of("isLike", target, "liked", count);
    }

    /**
     * 按有序集合的原始顺序返回公开资料，避免数据库批量查询打乱排名
     * @param id 笔记 ID
     * @return 最早点赞且尚未取消的前五位用户
     * @throws BlogException 笔记不存在
     */
    @Override
    public List<UserDTO> firstLikes(Long id) {
        if (!lambdaQuery().eq(Blog::getId, id).exists()) throw new BlogException(NOT_FOUND);
        var members = redis.opsForZSet().range(BLOG_LIKED_KEY + id, 0, 4);
        if (members == null || members.isEmpty()) return List.of();
        List<Long> ids = members.stream().map(Long::valueOf).toList();
        Map<Long, User> profiles = users.listByIds(ids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return ids.stream().map(profiles::get).filter(Objects::nonNull)
                .map(user -> BeanUtil.copyProperties(user, UserDTO.class)).toList();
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
            List<Long> ids = entries.stream().limit(size).map(entry -> Long.valueOf(entry.getValue())).toList();
            Map<Long, Blog> visible = baseMapper.visibleFeed(user, ids).stream()
                    .collect(Collectors.toMap(Blog::getId, Function.identity()));
            int scanned = 0;
            for (var entry : entries) {
                if (scanned == size || records.size() == size) break;
                // 游标跟随已扫描的成员，同分跨页时累计偏移，时间变化后重新计数。
                long time = entry.getScore().longValue();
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
