package com.ease2k.life.review;

import com.ease2k.life.review.entity.Blog;
import com.ease2k.life.review.service.BlogService;
import com.ease2k.life.review.service.ModerationService;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.user.utils.UserHolder;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;

import static com.ease2k.life.review.utils.RedisConstants.FEED_KEY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * 在独立测试库和 Redis 上启用真实调度，验证新进程无需请求触发即可处理动态。
 */
@Tag("review-db")
@Tag("redis")
@EnabledIfSystemProperty(named = "sale.test.port", matches = "[0-9]+")
@EnabledIfSystemProperty(named = "cache.test.port", matches = "[0-9]+")
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://127.0.0.1:${sale.test.port}/review_sale_test?serverTimezone=UTC",
        "spring.datasource.username=root", "spring.datasource.password=",
        "spring.data.redis.host=127.0.0.1", "spring.data.redis.port=${cache.test.port}", "spring.data.redis.password=",
        "review.seckill.consumer=false", "review.email-hmac-secret=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
})
class BlogFeedSchedulingTest {
    @Autowired BlogService blogs;
    @Autowired ModerationService moderation;
    @Autowired JdbcTemplate sql;
    @Autowired StringRedisTemplate redis;

    /**
     * 不直接调用投递方法，等待后台写入收件箱并确认数据库任务。
     */
    @Test
    void scheduledDelivery() {
        String key = FEED_KEY + 987661;
        UserDTO author = new UserDTO();
        author.setId(1L);
        UserHolder.saveUser(author);
        try {
            sql.update("INSERT INTO tb_follow(user_id,follow_user_id) VALUES(987661,1)");
            long id = blogs.publish(new Blog().setShopId(1L).setTitle("后台投递").setImages("/a").setContent("正文"));
            moderation.decide("blogs", id, 1L, new ModerationService.Decision(id, 2, false, "审核通过"));
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
                assertThat(redis.opsForZSet().score(key, Long.toString(id))).isNotNull();
                assertThat(sql.queryForObject("SELECT COUNT(*) FROM blog_feed_outbox WHERE blog_id=?", Integer.class, id))
                        .isZero();
            });
        } finally {
            UserHolder.removeUser();
            sql.update("DELETE FROM tb_follow WHERE user_id=987661 AND follow_user_id=1");
            redis.delete(key);
        }
    }
}
