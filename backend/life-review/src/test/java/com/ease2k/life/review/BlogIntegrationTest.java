package com.ease2k.life.review;

import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.review.service.BlogService;
import com.ease2k.life.review.service.BlogCommentsService;
import com.ease2k.life.user.utils.UserHolder;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import com.ease2k.life.review.entity.Blog;
import com.ease2k.life.review.service.FollowService;
import com.ease2k.life.review.constant.FollowMessageConstant;
import static com.ease2k.life.review.utils.RedisConstants.FEED_KEY;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static com.ease2k.life.review.constant.BlogMessageConstant.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 使用独立测试库的示例商户和用户验证笔记读写及 Redis 点赞榜
 */
@EnabledIfSystemProperty(named = "sale.test.port", matches = "[0-9]+")
@EnabledIfSystemProperty(named = "cache.test.port", matches = "[0-9]+")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:${sale.test.port}/review_sale_test?serverTimezone=UTC",
        "spring.datasource.username=root", "spring.datasource.password=",
        "spring.data.redis.host=127.0.0.1", "spring.data.redis.port=${cache.test.port}", "spring.data.redis.password=",
        "review.seckill.consumer=false", "review.email-hmac-secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "logging.level.com.ease2k.life.review=INFO"
})
class BlogIntegrationTest {
    @Autowired BlogCommentsService comments;
    @Autowired MockMvc mvc;
    @Autowired StringRedisTemplate redis;
    @Autowired FollowService follows;
    @Autowired BlogService blogs;
    @Autowired JdbcTemplate sql;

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
                {"shopId":1,"userId":2,"liked":99,"title":"探店","images":"/imgs/blogs/a.jpg","content":"正文"}
                """)).andExpect(jsonPath("$.success").value(true)).andReturn().getResponse().getContentAsString();
        long id = new ObjectMapper().readTree(response).get("data").asLong();
        mvc.perform(get("/blog/" + id)).andExpect(jsonPath("$.data.name").isNotEmpty())
                .andExpect(jsonPath("$.data.userId").value(1)).andExpect(jsonPath("$.data.liked").value(0))
                .andExpect(jsonPath("$.data.isLike").value(false));
        return id;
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
}
