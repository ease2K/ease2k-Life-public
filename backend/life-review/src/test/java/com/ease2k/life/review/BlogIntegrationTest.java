package com.ease2k.life.review;

import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.review.service.BlogService;
import com.ease2k.life.review.service.impl.BlogLikeRanking;
import com.ease2k.life.review.service.impl.BlogFeedWriter;
import com.ease2k.life.review.service.impl.BlogFeedDispatcher;
import com.ease2k.life.review.mapper.BlogFeedOutboxMapper;
import com.ease2k.life.review.mapper.BlogLikeMapper;
import com.ease2k.life.review.mapper.BlogLikeOutboxMapper;
import org.springframework.data.redis.RedisConnectionFailureException;
import static org.mockito.Mockito.mock;
import com.ease2k.life.review.service.BlogCommentsService;
import com.ease2k.life.user.utils.UserHolder;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import com.ease2k.life.review.entity.Blog;
import com.ease2k.life.review.service.FollowService;
import com.ease2k.life.review.constant.FollowMessageConstant;
import static com.ease2k.life.review.utils.RedisConstants.FEED_KEY;
import static com.ease2k.life.review.utils.RedisConstants.FOLLOW_LOCK_KEY;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static com.ease2k.life.review.constant.BlogMessageConstant.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 使用独立测试库的示例商户和用户验证笔记读写及点赞榜
 */
@Tag("review-db")
@EnabledIfSystemProperty(named = "sale.test.port", matches = "[0-9]+")
@Tag("redis")
@EnabledIfSystemProperty(named = "cache.test.port", matches = "[0-9]+")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:${sale.test.port}/review_sale_test?serverTimezone=UTC",
        "spring.datasource.username=root", "spring.datasource.password=",
        "spring.data.redis.host=127.0.0.1", "spring.data.redis.port=${cache.test.port}", "spring.data.redis.password=",
        // 手动触发调度，分别观察审核提交、投递失败和重试确认。
        "review.feed.max-entries=32", "review.feed.initial-ms=3600000",
        "review.blog-likes.initial-ms=3600000",
        "review.seckill.consumer=false", "review.email-hmac-secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "logging.level.com.ease2k.life.review=INFO"
})
class BlogIntegrationTest {
    @Autowired BlogCommentsService comments;
    @Autowired MockMvc mvc;
    @Autowired StringRedisTemplate redis;
    @Autowired FollowService follows;
    @Autowired TransactionTemplate tx;
    @Autowired BlogService blogs;
    @Autowired com.ease2k.life.review.service.ModerationService moderation;
    @Autowired com.ease2k.life.review.mapper.BlogMapper blogMapper;
    @Autowired JdbcTemplate sql;
    @Autowired BlogLikeMapper likes;
    @Autowired BlogLikeOutboxMapper outbox;
    @Autowired BlogLikeRanking ranking;
    @Autowired BlogFeedWriter feedWriter;
    @Autowired BlogFeedDispatcher dispatcher;
    @Autowired BlogFeedOutboxMapper feedOutbox;

    /**
     * 模拟已通过登录拦截器的用户，请求结束后由拦截器清理
     * @param id 当前用户 ID
     */
    private void login(long id) {
        UserDTO user = new UserDTO();
        user.setId(id);
        UserHolder.saveUser(user);
    }

    /**
     * 伪造作者和计数发布，验证公开详情只返回服务端确认的数据
     * @return 新建笔记 ID
     * @throws Exception 请求或响应解析失败
     */
    private long publish() throws Exception {
        login(1);
        String response = mvc.perform(post("/blog").contentType("application/json").content("""
                {"shopId":1,"hidden":0,"userId":2,"liked":99,"title":"探店","images":"/imgs/blogs/a.jpg","content":"正文"}
                """)).andExpect(jsonPath("$.success").value(true)).andReturn().getResponse().getContentAsString();
        long id = new ObjectMapper().readTree(response).get("data").asLong();
        // 即使伪造公开状态，审批前也只能在本人列表看到。
        mvc.perform(get("/blog/" + id)).andExpect(jsonPath("$.success").value(false));
        login(1);
        mvc.perform(get("/blog/of/me")).andExpect(jsonPath("$.data[0].hidden").value(2));
        approve(id);
        dispatcher.process();
        mvc.perform(get("/blog/" + id)).andExpect(jsonPath("$.data.name").isNotEmpty())
                .andExpect(jsonPath("$.data.userId").value(1)).andExpect(jsonPath("$.data.liked").value(0))
                .andExpect(jsonPath("$.data.isLike").value(false));
        return id;
    }

    /**
     * 通过真实审核服务发布测试笔记。
     * @param id 待审笔记
     */
    private void approve(long id) {
        moderation.decide("blogs", id, 1L,
                new com.ease2k.life.review.service.ModerationService.Decision(id, 2, false, "审核通过"));
    }

    /**
     * 模拟粉丝关注后作者提交并被驳回，验证无提前投递、无公开详情且重放审批失败。
     * @throws Exception 请求或响应解析失败
     */
    @Test
    void rejectedSubmission() throws Exception {
        login(1);
        try {
            sql.update("INSERT IGNORE INTO tb_follow(user_id,follow_user_id) VALUES(987654,1)");
            long id = blogs.publish(new Blog().setShopId(1L).setTitle("待审核").setImages("/a").setContent("正文"));
            assertThat(redis.opsForZSet().score(FEED_KEY + 987654, Long.toString(id))).isNull();
            moderation.decide("blogs", id, 1L,
                    new com.ease2k.life.review.service.ModerationService.Decision(id, 2, true, "重复发布"));
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> approve(id))
                    .isInstanceOf(com.ease2k.life.review.exception.ModerationException.class);
            mvc.perform(get("/blog/of/me")).andExpect(jsonPath("$.data[0].hidden").value(3));
            mvc.perform(get("/blog/" + id)).andExpect(jsonPath("$.success").value(false));
            assertThat(redis.opsForZSet().score(FEED_KEY + 987654, Long.toString(id))).isNull();
        } finally {
            sql.update("DELETE FROM tb_follow WHERE user_id=987654 AND follow_user_id=1");
            UserHolder.removeUser();
        }
    }

    /**
     * 发布后已预热正文，模拟点赞、评论、内容修订及隐藏，检查热读仍尊重数据库。
     * @throws Exception 请求或响应解析失败
     */
    @Test
    void cachedBodyVisibility() throws Exception {
        long id = publish();
        // 同版本热读必须省略三个大字段，接口从独立快照恢复正文。
        var warm = blogMapper.visibleState(id, blogs.detail(id).getUpdateTime());
        assertThat(warm.getTitle()).isNull();
        assertThat(warm.getImages()).isNull();
        assertThat(warm.getContent()).isNull();
        sql.update("UPDATE tb_blog SET liked=5,comments=2 WHERE id=?", id);
        mvc.perform(get("/blog/" + id)).andExpect(jsonPath("$.data.content").value("正文"))
                .andExpect(jsonPath("$.data.liked").value(5)).andExpect(jsonPath("$.data.comments").value(2));
        sql.update("UPDATE tb_blog SET content='修订',update_time=update_time+INTERVAL 1 SECOND WHERE id=?", id);
        mvc.perform(get("/blog/" + id)).andExpect(jsonPath("$.data.content").value("修订"));
        sql.update("UPDATE tb_blog SET hidden=1 WHERE id=?", id);
        mvc.perform(get("/blog/" + id)).andExpect(jsonPath("$.errorMsg").value(NOT_FOUND));
    }

    /**
     * 验证匿名写入被拒绝、笔记不存在和内容不完整时返回分类业务提示
     * @throws Exception 接口请求失败
     */
    @Test
    void boundaries() throws Exception {
        mvc.perform(post("/blog").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(put("/blog/like/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/blog/0")).andExpect(jsonPath("$.errorMsg").value(NOT_FOUND));
        login(1);
        mvc.perform(post("/blog").contentType("application/json").content("{}"))
                .andExpect(jsonPath("$.errorMsg").value(INVALID));
    }

    /**
     * 将示例笔记设为同赞，保留一篇高赞和一篇隐藏笔记，验证跨页排名完整且稳定
     * @throws Exception 请求或响应解析失败
     */
    @Test
    @Transactional("reviewTransactionManager")
    void hotBlogTiesAcrossPages() throws Exception {
        // 只在回滚事务内调整示例数据，隐藏笔记不能占用热门列表名额。
        // 排除其他用例发布的高赞笔记，避免依赖测试执行顺序。
        sql.update("UPDATE tb_blog SET hidden=1 WHERE id NOT BETWEEN 23 AND 45");
        sql.update("UPDATE tb_blog SET liked=10, hidden=0 WHERE id BETWEEN 23 AND 45");
        sql.update("UPDATE tb_blog SET liked=11 WHERE id IN (23,46)");
        List<Long> ids = new ArrayList<>();
        ObjectMapper mapper = new ObjectMapper();
        for (int page = 1; page <= 2; page++) {
            String response = mvc.perform(get("/blog/hot").param("current", String.valueOf(page)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(10))
                    .andReturn().getResponse().getContentAsString();
            mapper.readTree(response).get("data").forEach(blog -> ids.add(blog.get("id").asLong()));
        }
        assertThat(ids).containsExactly(23L, 45L, 44L, 43L, 42L, 41L, 40L, 39L, 38L, 37L,
                36L, 35L, 34L, 33L, 32L, 31L, 30L, 29L, 28L, 27L);
    }

    /**
     * 逆序点赞六人，验证仅展示前五名、取消后递补及重新点赞排到末尾
     * @throws Exception 接口请求失败
     */
    @Test
    void ranking() throws Exception {
        long id = publish();
        String email = UUID.randomUUID() + "@example.test";
        sql.update("INSERT INTO tb_user(email, nick_name) VALUES (?, '第六位')", email);
        Long sixth = sql.queryForObject("SELECT id FROM tb_user WHERE email=?", Long.class, email);
        for (long user : List.of(6L, 5L, 4L, 2L, 1L, sixth)) {
            login(user);
            mvc.perform(put("/blog/like/" + id)).andExpect(jsonPath("$.data.isLike").value(true));
        }
        mvc.perform(get("/blog/likes/" + id)).andExpect(jsonPath("$.data.length()").value(5))
                .andExpect(jsonPath("$.data[0].email").doesNotExist())
                .andExpect(jsonPath("$.data[0].id").value(6)).andExpect(jsonPath("$.data[4].id").value(1));
        login(6);
        mvc.perform(get("/blog/" + id)).andExpect(jsonPath("$.data.isLike").value(true));
        login(6);
        mvc.perform(put("/blog/like/" + id)).andExpect(jsonPath("$.data.isLike").value(false))
                .andExpect(jsonPath("$.data.liked").value(5));
        login(6);
        mvc.perform(put("/blog/like/" + id)).andExpect(jsonPath("$.data.liked").value(6));
        assertThat(blogs.firstLikes(id)).extracting(UserDTO::getId).containsExactly(5L, 4L, 2L, 1L, sixth);
    }

    /**
     * 模拟显式点赞和取消的网络重试，验证热门列表状态、空榜业务响应
     * @throws Exception 接口请求失败
     */
    @Test
    void explicitTarget() throws Exception {
        long id = publish();
        sql.update("UPDATE tb_blog SET liked=100000 WHERE id=?", id);
        for (int i = 0; i < 2; i++) {
            login(1);
            mvc.perform(put("/blog/like/" + id).param("liked", "true"))
                    .andExpect(jsonPath("$.data.liked").value(100001));
        }
        login(1);
        mvc.perform(get("/blog/hot")).andExpect(jsonPath("$.data[0].id").value(id))
                .andExpect(jsonPath("$.data[0].isLike").value(true));
        for (int i = 0; i < 2; i++) {
            login(1);
            mvc.perform(put("/blog/like/" + id).param("liked", "false"))
                    .andExpect(jsonPath("$.data.liked").value(100000));
        }
        mvc.perform(get("/blog/likes/" + id)).andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    /**
     * 同一账号并发重试点赞，历史计数仅增加一次，个人列表与详情状态一致
     * @throws Exception 请求、并发任务或等待失败
     */
    @Test
    void retryLike() throws Exception {
        long id = publish();
        sql.update("UPDATE tb_blog SET liked=50 WHERE id=?", id);
        try (var pool = Executors.newFixedThreadPool(6)) {
            List<Future<?>> tasks = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                tasks.add(pool.submit(() -> {
                    login(1);
                    try {
                        assertThat(blogs.like(id, true)).containsEntry("liked", 51);
                    } finally {
                        UserHolder.removeUser();
                    }
                }));
            }
            for (var task : tasks) task.get(10, TimeUnit.SECONDS);
        }
        login(1);
        mvc.perform(get("/blog/of/me")).andExpect(jsonPath("$.data[0].id").value(id))
                .andExpect(jsonPath("$.data[0].isLike").value(true));
        mvc.perform(get("/blog/" + id)).andExpect(jsonPath("$.data.isLike").value(false))
                .andExpect(jsonPath("$.data.liked").value(51));
    }
    /**
     * 分别并发提交同一账号与不同账号，核对明细、计数和合并任务。
     * @throws Exception 并发请求或等待失败
     */
    @Test
    void concurrentLikes() throws Exception {
        long id = publish();
        sql.update("UPDATE tb_blog SET liked=50 WHERE id=?", id);
        try (var pool = Executors.newFixedThreadPool(16)) {
            for (boolean same : List.of(true, false)) {
                List<Future<?>> tasks = new ArrayList<>();
                for (int i = 0; i < 100; i++) {
                    long user = same ? 1 : 10000 + i;
                    tasks.add(pool.submit(() -> {
                        login(user);
                        try {
                            assertThat(blogs.like(id, true)).containsEntry("isLike", true);
                        } finally {
                            UserHolder.removeUser();
                        }
                    }));
                }
                for (var task : tasks) task.get(20, TimeUnit.SECONDS);
                int expected = same ? 1 : 101;
                assertThat(sql.queryForObject("SELECT COUNT(*) FROM tb_blog_like WHERE blog_id=?", Integer.class, id))
                        .isEqualTo(expected);
                assertThat(sql.queryForObject("SELECT liked FROM tb_blog WHERE id=?", Integer.class, id))
                        .isEqualTo(50 + expected);
                assertThat(sql.queryForObject("SELECT COUNT(*) FROM blog_like_outbox WHERE blog_id=?", Integer.class, id))
                        .isOne();
            }
        }
    }

    /**
     * 同一账号分批并发切换，每批点赞与取消次数应相等，最终明细和榜单均为空。
     * @throws Exception 请求或并发等待失败
     */
    @Test
    void concurrentToggles() throws Exception {
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int round = 0; round < 40; round++) {
                long id = publish();
                // 每批先让八个线程同时起跑，增加同一唯一键的竞争。
                var start = new CyclicBarrier(8);
                List<Future<Boolean>> tasks = new ArrayList<>();
                for (int i = 0; i < 40; i++) {
                    boolean first = i < 8;
                    tasks.add(pool.submit(() -> {
                        login(1);
                        try {
                            if (first) start.await(10, TimeUnit.SECONDS);
                            var result = blogs.like(id, null);
                            boolean liked = (boolean) result.get("isLike");
                            assertThat(result.get("liked")).isEqualTo(liked ? 1 : 0);
                            return liked;
                        } finally {
                            UserHolder.removeUser();
                        }
                    }));
                }
                int added = 0;
                for (var task : tasks) {
                    if (task.get(20, TimeUnit.SECONDS)) added++;
                }
                assertThat(added).isEqualTo(20);
                assertThat(blogs.detail(id).getLiked()).isZero();
                assertThat(likes.firstUserIds(id)).isEmpty();
                assertThat(blogs.firstLikes(id)).isEmpty();
            }
        }
    }

    /**
     * 同一账号混用新旧客户端，验证每次响应的状态、历史基数和最终关系一致。
     * @throws Exception 并发请求或等待失败
     */
    @Test
    void mixedLikeRequests() throws Exception {
        long id = publish();
        sql.update("UPDATE tb_blog SET liked=50 WHERE id=?", id);
        try (var pool = Executors.newFixedThreadPool(8)) {
            List<Future<?>> tasks = new ArrayList<>();
            Boolean[] targets = {true, null, false, null};
            for (int i = 0; i < 200; i++) {
                Boolean target = targets[i % targets.length];
                tasks.add(pool.submit(() -> {
                    login(1);
                    try {
                        var result = blogs.like(id, target);
                        if (target != null) assertThat(result).containsEntry("isLike", target);
                        assertThat(result.get("liked")).isEqualTo((boolean) result.get("isLike") ? 51 : 50);
                    } finally {
                        UserHolder.removeUser();
                    }
                }));
            }
            for (var task : tasks) task.get(20, TimeUnit.SECONDS);
        }
        var users = likes.firstUserIds(id);
        assertThat(users).isSubsetOf(1L).doesNotHaveDuplicates();
        assertThat(blogs.detail(id).getLiked()).isEqualTo(50 + users.size());
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM blog_like_outbox WHERE blog_id=?", Integer.class, id))
                .isOne();
    }

    /**
     * 隐藏笔记在写入前拒绝点赞，不产生明细和同步任务。
     * @throws Exception 请求失败
     */
    @Test
    void hiddenLikeRollsBack() throws Exception {
        long id = publish();
        sql.update("UPDATE tb_blog SET hidden=1 WHERE id=?", id);
        login(1);
        mvc.perform(put("/blog/like/" + id).param("liked", "true")).andExpect(jsonPath("$.errorMsg").value(NOT_FOUND));
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM tb_blog_like WHERE blog_id=?", Integer.class, id)).isZero();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM blog_like_outbox WHERE blog_id=?", Integer.class, id)).isZero();
    }

    /**
     * 模拟存量明细与零计数不一致，扣减失败必须回滚删除并保留原同步版本。
     * @throws Exception 接口调用失败
     */
    @Test
    void failedAdjustmentRollsBackRemoval() throws Exception {
        long id = publish();
        login(1);
        mvc.perform(put("/blog/like/" + id).param("liked", "true")).andExpect(jsonPath("$.success").value(true));
        String version = likes.visibleVersion(id);
        assertThat(version).isNotEmpty();
        sql.update("UPDATE tb_blog SET liked=0 WHERE id=?", id);
        login(1);
        mvc.perform(put("/blog/like/" + id)).andExpect(jsonPath("$.errorMsg").value(SAVE_FAILED));
        assertThat(likes.firstUserIds(id)).containsExactly(1L);
        assertThat(likes.visibleVersion(id)).isEqualTo(version);
        assertThat(blogs.detail(id).getLiked()).isZero();
    }

    /**
     * 模拟缓存断连、恢复及旧任务迟到，验证失败退避和版本确认条件。
     * @throws Exception 请求失败
     */
    @Test
    void retryRanking() throws Exception {
        ranking.process();
        long id = publish();
        login(1);
        mvc.perform(put("/blog/like/" + id).param("liked", "true")).andExpect(jsonPath("$.data.liked").value(1));
        var old = outbox.pending().stream().filter(task -> task.blogId() == id).findFirst().orElseThrow();
        StringRedisTemplate unavailable = mock(StringRedisTemplate.class, invocation -> {
            throw new RedisConnectionFailureException("模拟点赞缓存断连");
        });
        new BlogLikeRanking(likes, outbox, unavailable).process();
        assertThat(sql.queryForObject("SELECT retry_count FROM blog_like_outbox WHERE blog_id=? AND pending=1",
                Integer.class, id)).isOne();
        assertThat(likes.firstUserIds(id)).containsExactly(1L);
        sql.update("UPDATE blog_like_outbox SET next_retry_time=UTC_TIMESTAMP(6) WHERE blog_id=?", id);
        ranking.process();
        String key = "blog:rank:" + id + ":" + old.version();
        assertThat(redis.opsForZSet().range(key, 0, -1)).containsExactly("#1", "1");
        assertThat(outbox.retry(old)).isZero();
        login(1);
        mvc.perform(put("/blog/like/" + id).param("liked", "false")).andExpect(jsonPath("$.data.liked").value(0));
        assertThat(outbox.complete(old)).isZero();
        assertThat(outbox.retry(old)).isZero();
        var current = outbox.pending().stream().filter(task -> task.blogId() == id).findFirst().orElseThrow();
        ranking.process();
        assertThat(redis.opsForZSet().range("blog:rank:" + id + ":" + current.version(), 0, -1))
                .containsExactly("#0");
        assertThat(outbox.pending()).doesNotContain(current);
    }

    /**
     * 模拟榜单丢失、部分丢失和旧版本迟到，验证按明细重建及隐藏后的可见性。
     * @throws Exception 请求失败
     */
    @Test
    void rebuildRanking() throws Exception {
        long id = publish();
        for (long user : List.of(6L, 1L, 2L)) {
            login(user);
            mvc.perform(put("/blog/like/" + id).param("liked", "true")).andExpect(jsonPath("$.success").value(true));
        }
        // 同分时按明细 ID 排序，不能让 Redis 按用户编号打破平局。
        sql.update("UPDATE tb_blog_like SET create_time='2026-01-01' WHERE blog_id=?", id);
        ranking.process();
        String key = "blog:rank:" + id + ":" + likes.visibleVersion(id);
        assertThat(redis.delete(key)).isTrue();
        assertThat(blogs.firstLikes(id)).extracting(UserDTO::getId).containsExactly(6L, 1L, 2L);
        assertThat(redis.opsForZSet().range(key, 0, -1)).containsExactly("#3", "6", "1", "2");
        assertThat(redis.getExpire(key)).isPositive();
        redis.opsForZSet().remove(key, "1");
        assertThat(blogs.firstLikes(id)).extracting(UserDTO::getId).containsExactly(6L, 1L, 2L);
        assertThat(redis.opsForZSet().zCard(key)).isEqualTo(4);
        login(6);
        mvc.perform(put("/blog/like/" + id).param("liked", "false")).andExpect(jsonPath("$.data.liked").value(2));
        redis.opsForZSet().add(key, "6", 1);
        assertThat(blogs.firstLikes(id)).extracting(UserDTO::getId).containsExactly(1L, 2L);
        sql.update("UPDATE tb_blog SET hidden=1 WHERE id=?", id);
        mvc.perform(get("/blog/likes/" + id)).andExpect(jsonPath("$.errorMsg").value(NOT_FOUND));
    }

    /**
     * 已有用户身份时，点赞和榜单均可在缓存服务停止的独立环境中运行。
     * @throws Exception 请求失败
     */
    @Test
    void databaseFallback() throws Exception {
        long id = publish();
        login(1);
        mvc.perform(put("/blog/like/" + id).param("liked", "true")).andExpect(jsonPath("$.data.liked").value(1));
        login(1);
        mvc.perform(get("/blog/" + id)).andExpect(jsonPath("$.data.isLike").value(true));
        assertThat(blogs.firstLikes(id)).extracting(UserDTO::getId).containsExactly(1L);
        login(1);
        mvc.perform(put("/blog/like/" + id).param("liked", "false")).andExpect(jsonPath("$.data.liked").value(0));
        assertThat(blogs.firstLikes(id)).isEmpty();
    }

    /**
     * 在另一事务持有发起人行锁时完成关注与取关，验证写入不再串行锁定账号。
     */
    @Test
    void followWithoutUserLock() {
        try (var pool = Executors.newSingleThreadExecutor()) {
            tx.executeWithoutResult(status -> {
                assertThat(sql.queryForObject("SELECT id FROM tb_user WHERE id=2 FOR UPDATE", Long.class))
                        .isEqualTo(2L);
                var result = pool.submit(() -> {
                    login(2);
                    try {
                        return follows.change(6L, true) && !follows.change(6L, false);
                    } finally {
                        UserHolder.removeUser();
                    }
                });
                // 超时后先退出外层事务释放锁，再关闭线程池。
                assertThat(result).succeedsWithin(5, TimeUnit.SECONDS).isEqualTo(true);
            });
        } finally {
            sql.update("DELETE FROM tb_follow WHERE user_id=2 AND follow_user_id=6");
        }
    }

    /**
     * 重放关注请求保留历史关系，同时允许清理目标账号已消失的旧关系。
     * @throws Exception 接口调用失败
     */
    @Test
    void followReplayPreservesRecord() throws Exception {
        try {
            sql.update("INSERT INTO tb_follow(user_id,follow_user_id,create_time) VALUES(6,2,'2020-01-01'),(6,0,NOW())");
            String relation = "SELECT id,create_time FROM tb_follow WHERE user_id=6 AND follow_user_id=2";
            var before = sql.queryForMap(relation);
            login(6);
            mvc.perform(put("/follow/2/true")).andExpect(jsonPath("$.data").value(true));
            assertThat(sql.queryForMap(relation)).isEqualTo(before);
            login(6);
            mvc.perform(put("/follow/0/false")).andExpect(jsonPath("$.data").value(false));
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM tb_follow WHERE user_id=6 AND follow_user_id=0",
                    Integer.class)).isZero();
            login(0);
            mvc.perform(put("/follow/2/true")).andExpect(jsonPath("$.errorMsg").value(FollowMessageConstant.MISSING));
        } finally {
            sql.update("DELETE FROM tb_follow WHERE (user_id=6 AND follow_user_id IN (0,2)) OR (user_id=0 AND follow_user_id=2)");
        }
    }

    /**
     * 外层事务回滚前，其他线程对同一关系取关应超时，其他关系仍可写入。
     * 回滚及后续独立提交均应释放关系锁。
     */
    @Test
    void followLockUntilCompletion() {
        String key = FOLLOW_LOCK_KEY + "2:1";
        try (var pool = Executors.newSingleThreadExecutor()) {
            login(2);
            tx.executeWithoutResult(status -> {
                assertThat(follows.change(1L, true)).isTrue();
                assertThat(redis.hasKey(key)).isTrue();
                var result = pool.submit(() -> {
                    login(2);
                    try {
                        // 对另一个目标执行幂等取关，确认没有锁住整个账号。
                        assertThat(follows.change(6L, false)).isFalse();
                        return mvc.perform(put("/follow/1/false"))
                                .andExpect(jsonPath("$.success").value(false))
                                .andExpect(jsonPath("$.errorMsg").value(FollowMessageConstant.BUSY))
                                .andReturn().getResponse().getStatus();
                    } finally {
                        UserHolder.removeUser();
                    }
                });
                assertThat(result).succeedsWithin(8, TimeUnit.SECONDS).isEqualTo(200);
                status.setRollbackOnly();
            });
            assertThat(redis.hasKey(key)).isFalse();
            assertThat(follows.isFollowing(1L)).isFalse();
            assertThat(follows.change(1L, true)).isTrue();
            assertThat(redis.hasKey(key)).isFalse();
        } finally {
            UserHolder.removeUser();
            sql.update("DELETE FROM tb_follow WHERE user_id=2 AND follow_user_id=1");
        }
    }

    /**
     * 同一关系并发关注和取关时，以最后一次已完成的串行请求确定最终状态。
     * @throws Exception 并发任务执行失败或超时
     */
    @Test
    void mixedFollowRequests() throws Exception {
        try (var pool = Executors.newFixedThreadPool(6)) {
            var start = new CyclicBarrier(6);
            var tasks = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 6; i++) {
                boolean target = i % 2 == 0;
                tasks.add(pool.submit(() -> {
                    login(2);
                    try {
                        // 每轮同时起跑，重复覆盖关系被删除后重新插入的时间窗口。
                        for (int round = 1; round < 20; round++) {
                            start.await(5, TimeUnit.SECONDS);
                            assertThat(follows.change(1L, target)).isEqualTo(target);
                        }
                        start.await(5, TimeUnit.SECONDS);
                        return follows.change(1L, target);
                    } finally {
                        UserHolder.removeUser();
                    }
                }));
            }
            for (int i = 0; i < tasks.size(); i++) {
                assertThat(tasks.get(i).get(10, TimeUnit.SECONDS)).isEqualTo(i % 2 == 0);
            }
            // 并发提交次序不固定，先验证唯一性，再检查显式设置后的持久化状态。
            String count = "SELECT COUNT(*) FROM tb_follow WHERE user_id=2 AND follow_user_id=1";
            assertThat(sql.queryForObject(count, Integer.class)).isBetween(0, 1);
            login(2);
            assertThat(follows.change(1L, true)).isTrue();
            assertThat(sql.queryForObject(count, Integer.class)).isOne();
            assertThat(follows.change(1L, false)).isFalse();
            assertThat(sql.queryForObject(count, Integer.class)).isZero();
        } finally {
            UserHolder.removeUser();
            sql.update("DELETE FROM tb_follow WHERE user_id=2 AND follow_user_id=1");
        }
    }

    /**
     * 并发关注只写入一行，验证共同关注、粉丝投递、取关与登录边界
     * @throws Exception 接口调用或并发任务失败
     */
    @Test
    void followAndDeliver() throws Exception {
        mvc.perform(get("/blog/of/follow")).andExpect(status().isUnauthorized());
        mvc.perform(put("/follow/1/true")).andExpect(status().isUnauthorized());
        login(2);
        mvc.perform(put("/follow/2/true")).andExpect(jsonPath("$.errorMsg").value(FollowMessageConstant.SELF));
        login(2);
        mvc.perform(put("/follow/0/true")).andExpect(jsonPath("$.errorMsg").value(FollowMessageConstant.MISSING));
        try (var pool = Executors.newFixedThreadPool(6)) {
            var tasks = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 6; i++) {
                tasks.add(pool.submit(() -> {
                    login(2);
                    try {
                        return follows.change(1L, true);
                    } finally {
                        UserHolder.removeUser();
                    }
                }));
            }
            for (var task : tasks) assertThat(task.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM tb_follow WHERE user_id=2 AND follow_user_id=1",
                    Integer.class)).isOne();
            login(2);
            mvc.perform(get("/follow/or/not/1")).andExpect(jsonPath("$.data").value(true));
            login(6);
            mvc.perform(put("/follow/1/true")).andExpect(jsonPath("$.data").value(true));
            login(2);
            mvc.perform(get("/follow/common/6")).andExpect(jsonPath("$.data[0].id").value(1))
                    .andExpect(jsonPath("$.data[0].email").doesNotExist());
            long id = publish();
            login(2);
            mvc.perform(get("/blog/of/follow")).andExpect(jsonPath("$.data.list[0].id").value(id))
                    .andExpect(jsonPath("$.data.list[0].name").isNotEmpty())
                    .andExpect(jsonPath("$.data.list[0].isLike").value(false));
            assertThat(redis.opsForZSet().score(FEED_KEY + 6, Long.toString(id))).isNotNull();
            assertThat(redis.opsForZSet().score(FEED_KEY + 4, Long.toString(id))).isNull();
            for (int i = 0; i < 2; i++) {
                login(2);
                mvc.perform(put("/follow/1/false")).andExpect(jsonPath("$.data").value(false));
            }
            long next = publish();
            assertThat(redis.opsForZSet().score(FEED_KEY + 2, Long.toString(next))).isNull();
            login(2);
            mvc.perform(get("/blog/of/follow")).andExpect(jsonPath("$.data.list").isEmpty());
        } finally {
            sql.update("DELETE FROM tb_follow WHERE user_id IN (2,6) AND follow_user_id=1");
            redis.delete(List.of(FEED_KEY + 2, FEED_KEY + 6));
            UserHolder.removeUser();
        }
    }

    /**
     * 同毫秒跨三页，翻页期间插入更新的笔记，验证偏移累加、顺序和末页
     */
    @Test
    void scrollTies() {
        String key = FEED_KEY + 5;
        List<Long> ids = new ArrayList<>();
        try {
            login(5);
            follows.change(1L, true);
            login(1);
            for (int i = 0; i < 23; i++) {
                long id = blogs.publish(new Blog().setShopId(1L).setTitle("分页").setImages("/a").setContent("正文"));
                approve(id);
                dispatcher.process();
                ids.add(id);
                redis.opsForZSet().add(key, Long.toString(id), i == 0 ? 99 : 100);
            }
            login(5);
            var first = blogs.feed(100, 0);
            assertThat(first.getOffset()).isEqualTo(10);
            redis.opsForZSet().add(key, "99999999", 101);
            var second = blogs.feed(first.getMinTime(), first.getOffset());
            assertThat(second.getOffset()).isEqualTo(20);
            assertThat(second.isHasMore()).isTrue();
            var end = blogs.feed(second.getMinTime(), second.getOffset());
            assertThat(end.getMinTime()).isEqualTo(99);
            assertThat(end.getOffset()).isOne();
            assertThat(end.isHasMore()).isFalse();
            var actual = new ArrayList<Long>();
            for (var page : List.of(first, second, end)) {
                page.getList().forEach(blog -> actual.add(blog.getId()));
            }
            assertThat(actual).containsExactlyInAnyOrderElementsOf(ids);
            assertThat(actual).containsExactlyElementsOf(redis.opsForZSet().reverseRangeByScore(key, 0, 100)
                    .stream().map(Long::valueOf).toList());
        } finally {
            sql.update("DELETE FROM tb_follow WHERE user_id=5 AND follow_user_id=1");
            redis.delete(key);
            UserHolder.removeUser();
        }
    }

    /**
     * 模拟伪造作者和楼层，验证实际身份与楼层由服务端决定
     * @param blog 笔记 ID
     * @param user 当前用户
     * @param answer 被回复的评论 ID
     * @return 新评论 ID
     * @throws Exception 请求失败
     */
    private long comment(long blog, long user, Long answer) throws Exception {
        login(user);
        String json = mvc.perform(post("/blog-comments/" + blog).contentType("application/json").content("""
                {"content":" 测试评论 ","answerId":%s,"parentId":99,"userId":999,"liked":10}
                """.formatted(answer))).andExpect(jsonPath("$.success").value(true))
                .andReturn().getResponse().getContentAsString();
        return new ObjectMapper().readTree(json).get("data").asLong();
    }

    /**
     * 验证回复扁平化、跨篇隔离、删除权限、删除占位和可见计数
     * @throws Exception 请求失败
     */
    @Test
    void commentThreads() throws Exception {
        long blog = publish();
        String path = "/blog-comments/" + blog;
        String list = "/blog-comments/of/" + blog;
        mvc.perform(post(path).contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(delete(path + "/item/1")).andExpect(status().isUnauthorized());
        mvc.perform(put(path + "/item/1/like?liked=true")).andExpect(status().isUnauthorized());
        login(1);
        mvc.perform(post(path).contentType("application/json").content("{\"content\":\"  \"}"))
                .andExpect(jsonPath("$.success").value(false));
        long root = comment(blog, 1, null);
        long reply = comment(blog, 2, root);
        long nested = comment(blog, 1, reply);
        mvc.perform(get(list)).andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].userId").value(1))
                .andExpect(jsonPath("$.data.items[0].liked").value(0))
                .andExpect(jsonPath("$.data.items[0].replies").value(2));
        mvc.perform(get(list + "?parent=" + root)).andExpect(jsonPath("$.data.items[0].id").value(nested))
                .andExpect(jsonPath("$.data.items[0].parentId").value(root))
                .andExpect(jsonPath("$.data.items[0].answerId").value(reply))
                .andExpect(jsonPath("$.data.items[0].answerName").isNotEmpty());
        login(2);
        mvc.perform(post("/blog-comments/4").contentType("application/json")
                .content("{\"content\":\"x\",\"answerId\":" + root + "}")).andExpect(jsonPath("$.success").value(false));
        login(2);
        mvc.perform(delete(path + "/item/" + root)).andExpect(jsonPath("$.success").value(false));
        login(1);
        mvc.perform(delete(path + "/item/" + root)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(list)).andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.items[0].deleted").value(true))
                .andExpect(jsonPath("$.data.items[0].content").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].userId").doesNotExist());
        mvc.perform(get("/blog/" + blog)).andExpect(jsonPath("$.data.comments").value(2));
        login(1);
        mvc.perform(put(path + "/item/" + root + "/like?liked=true")).andExpect(jsonPath("$.success").value(false));
        login(2);
        mvc.perform(delete(path + "/item/" + reply)).andExpect(jsonPath("$.success").value(true));
        login(1);
        mvc.perform(delete(path + "/item/" + nested)).andExpect(jsonPath("$.success").value(true));
        mvc.perform(get(list)).andExpect(jsonPath("$.data.items").isEmpty()).andExpect(jsonPath("$.data.total").value(0));
    }

    /**
     * 隐藏根评论时不能单独读取或操作其回复，非法页码与过长内容返回业务错误
     * @throws Exception 请求失败
     */
    @Test
    void commentVisibility() throws Exception {
        long blog = publish();
        long root = comment(blog, 1, null);
        long reply = comment(blog, 2, root);
        String list = "/blog-comments/of/" + blog;
        sql.update("UPDATE tb_blog_comments SET status=2 WHERE id=?", root);
        mvc.perform(get(list + "?parent=" + root)).andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(list + "?current=0")).andExpect(jsonPath("$.success").value(false));
        login(1);
        mvc.perform(put("/blog-comments/" + blog + "/item/" + reply + "/like?liked=true"))
                .andExpect(jsonPath("$.success").value(false));
        login(1);
        mvc.perform(post("/blog-comments/" + blog).contentType("application/json")
                .content(new ObjectMapper().writeValueAsString(java.util.Map.of("content", "字".repeat(256)))))
                .andExpect(jsonPath("$.success").value(false));
    }

    /**
     * 并发重复点赞和追加回复，校验热门排序、跨页、取消点赞与计数
     * @throws Exception 请求或线程执行失败
     */
    @Test
    void commentConcurrency() throws Exception {
        long blog = publish();
        long root = comment(blog, 1, null);
        String list = "/blog-comments/of/" + blog;
        String like = "/blog-comments/" + blog + "/item/" + root + "/like";
        try (var pool = Executors.newFixedThreadPool(4)) {
            List<Future<?>> tasks = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                tasks.add(pool.submit(() -> {
                    login(2);
                    try {
                        comments.like(blog, root, true);
                        comments.publish(blog, "新评论", null);
                        comments.publish(blog, "新回复", root);
                    } finally {
                        UserHolder.removeUser();
                    }
                }));
            }
            for (var task : tasks) task.get(15, TimeUnit.SECONDS);
        }
        mvc.perform(get(list)).andExpect(jsonPath("$.data.hasMore").value(true))
                .andExpect(jsonPath("$.data.items.length()").value(10));
        mvc.perform(get(list + "?current=2")).andExpect(jsonPath("$.data.items[0].id").value(root));
        login(2);
        mvc.perform(get(list + "?sort=hot")).andExpect(jsonPath("$.data.items[0].id").value(root))
                .andExpect(jsonPath("$.data.items[0].liked").value(1))
                .andExpect(jsonPath("$.data.items[0].isLike").value(true))
                .andExpect(jsonPath("$.data.items[0].replies").value(10));
        mvc.perform(get("/blog/" + blog)).andExpect(jsonPath("$.data.comments").value(21));
        login(2);
        mvc.perform(put(like + "?liked=false")).andExpect(jsonPath("$.data").value(0));
    }

    /**
     * 模拟同一批次重复投递及晚到重试，已被容量淘汰的旧动态不能重新挤掉新动态。
     */
    @Test
    void replayKeepsFeedOrder() {
        String key = FEED_KEY + 987656;
        var batch = List.of(new BlogFeedWriter.Delivery(101, 987656, 1),
                new BlogFeedWriter.Delivery(102, 987656, 2));
        try {
            feedWriter.deliver(batch);
            feedWriter.deliver(batch);
            assertThat(redis.opsForZSet().zCard(key)).isEqualTo(2);
            for (int i = 3; i <= 33; i++) redis.opsForZSet().add(key, "new" + i, i);
            feedWriter.deliver(batch);
            assertThat(redis.opsForZSet().score(key, "101")).isNull();
            assertThat(redis.opsForZSet().score(key, "102")).isEqualTo(2d);
            assertThat(redis.opsForZSet().score(key, "new33")).isEqualTo(33d);
            assertThat(redis.opsForZSet().zCard(key)).isEqualTo(32);
        } finally {
            redis.delete(key);
        }
    }

    /**
     * 模拟审批成功后外层事务回滚，满容量收件箱必须保留全部旧动态。
     */
    @Test
    void rollbackKeepsInbox() {
        String key = FEED_KEY + 987655;
        login(1);
        try {
            sql.update("INSERT INTO tb_follow(user_id,follow_user_id) VALUES(987655,1)");
            for (int i = 0; i < 32; i++) redis.opsForZSet().add(key, "history" + i, i + 1);
            long id = blogs.publish(new Blog().setShopId(1L).setTitle("回滚").setImages("/a").setContent("正文"));
            tx.executeWithoutResult(status -> {
                approve(id);
                assertThat(sql.queryForObject("SELECT COUNT(*) FROM blog_feed_outbox WHERE blog_id=? AND fan_id=987655",
                        Integer.class, id)).isOne();
                status.setRollbackOnly();
            });
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM blog_feed_outbox WHERE blog_id=?", Integer.class, id)).isZero();
            dispatcher.process();
            assertThat(blogMapper.selectById(id).getHidden()).isEqualTo(2);
            assertThat(redis.opsForZSet().score(key, "history0")).isEqualTo(1d);
            assertThat(redis.opsForZSet().score(key, Long.toString(id))).isNull();
            assertThat(redis.opsForZSet().zCard(key)).isEqualTo(32);
        } finally {
            sql.update("DELETE FROM tb_follow WHERE user_id=987655 AND follow_user_id=1");
            redis.delete(key);
            UserHolder.removeUser();
        }
    }

    /**
     * 模拟审核提交后切换关注关系，再用真实 Redis 错误类型制造流水线部分成功。
     * 新实例重放时必须保留原快照、固定分数和退避，过期回执不能复活已确认任务。
     */
    @Test
    void feedOutboxRecovery() {
        String first = FEED_KEY + 987657;
        String broken = FEED_KEY + 987658;
        String late = FEED_KEY + 987659;
        login(1);
        long id = blogs.publish(new Blog().setShopId(1L).setTitle("可靠投递").setImages("/a").setContent("正文"));
        try {
            sql.update("INSERT INTO tb_follow(user_id,follow_user_id) VALUES(987657,1),(987658,1)");
            approve(id);
            String member = Long.toString(id);
            assertThat(redis.opsForZSet().score(first, member)).isNull();
            sql.update("DELETE FROM tb_follow WHERE user_id=987657 AND follow_user_id=1");
            sql.update("INSERT INTO tb_follow(user_id,follow_user_id) VALUES(987659,1)");
            var snapshot = feedOutbox.pending().stream().filter(task -> task.blogId() == id).toList();
            assertThat(snapshot).extracting(BlogFeedOutboxMapper.Task::fanId)
                    .contains(987657L, 987658L).doesNotContain(987659L);
            double score = snapshot.getFirst().score();
            // 以数据库记录的起始时间校验退避，避免断言依赖测试线程能在一秒内恢复。
            var started = sql.queryForObject("SELECT UTC_TIMESTAMP(6)", java.time.LocalDateTime.class);
            redis.opsForValue().set(broken, "wrong-type");
            dispatcher.process();
            assertThat(blogMapper.selectById(id).getHidden()).isZero();
            assertThat(redis.opsForZSet().score(first, member)).isEqualTo(score);
            // 模拟另一实例晚到的失败通知，同一轮不能重复增加失败次数。
            feedOutbox.retry(snapshot);
            assertThat(sql.queryForList("SELECT retry_count FROM blog_feed_outbox WHERE blog_id=?", Integer.class, id))
                    .hasSize(snapshot.size()).containsOnly(1);
            assertThat(sql.queryForObject("SELECT MIN(next_retry_time) FROM blog_feed_outbox WHERE blog_id=?",
                    java.time.LocalDateTime.class, id)).isAfterOrEqualTo(started.plusSeconds(1));
            redis.delete(broken);
            sql.update("UPDATE blog_feed_outbox SET next_retry_time=UTC_TIMESTAMP(6) WHERE blog_id=?", id);
            new BlogFeedDispatcher(feedOutbox, feedWriter).process();
            assertThat(redis.opsForZSet().score(first, member)).isEqualTo(score);
            assertThat(redis.opsForZSet().score(broken, member)).isEqualTo(score);
            assertThat(redis.opsForZSet().score(late, member)).isNull();
            feedOutbox.retry(snapshot);
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM blog_feed_outbox WHERE blog_id=?", Integer.class, id)).isZero();
        } finally {
            sql.update("DELETE FROM tb_follow WHERE user_id BETWEEN 987657 AND 987659 AND follow_user_id=1");
            sql.update("DELETE FROM blog_feed_outbox WHERE blog_id=?", id);
            redis.delete(List.of(first, broken, late));
            UserHolder.removeUser();
        }
    }

    /**
     * 一次性库构造跨批次粉丝。用同一条笔记的投递分数和收件箱大小核对批次边界。
     * @throws Exception 发布失败
     */
    @Test
    void feedBatches() throws Exception {
        var keys = java.util.stream.LongStream.rangeClosed(380001, 384097)
                .mapToObj(id -> FEED_KEY + id).toList();
        try {
            sql.update("""
                    INSERT INTO tb_follow(user_id,follow_user_id)
                    WITH RECURSIVE seq(n) AS (SELECT 0 UNION ALL SELECT n+1 FROM seq WHERE n<64)
                    SELECT 380001+a.n*65+b.n,1 FROM seq a CROSS JOIN seq b WHERE a.n*65+b.n<4097
                    """);
            // 只有首个收件箱超限，同分成员从最小字典序开始移除，其他收件人不受影响。
            for (int i = 10; i < 42; i++) redis.opsForZSet().add(keys.getFirst(), "old" + i, 1);
            long start = System.nanoTime();
            long id = publish();
            assertThat(sql.queryForObject("SELECT COUNT(*) FROM blog_feed_outbox WHERE blog_id=?", Integer.class, id)).isZero();
            System.out.printf("FEED fans=4097 elapsed=%.2fms%n", (System.nanoTime() - start) / 1e6);
            assertThat(redis.opsForZSet().zCard(keys.getFirst())).isEqualTo(32);
            assertThat(redis.opsForZSet().score(keys.getFirst(), "old10")).isNull();
            assertThat(redis.opsForZSet().score(keys.getFirst(), "old11")).isNotNull();
            assertThat(redis.opsForZSet().zCard(keys.getLast())).isOne();
            var scores = redis.executePipelined((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
                for (String key : keys) {
                    connection.zSetCommands().zScore(key.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                            Long.toString(id).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                return null;
            });
            assertThat(scores).hasSize(4097).doesNotContainNull().containsOnly(scores.getFirst());
        } finally {
            sql.update("DELETE FROM tb_follow WHERE user_id BETWEEN 380001 AND 384097 AND follow_user_id=1");
            redis.delete(keys);
            UserHolder.removeUser();
        }
    }
}
