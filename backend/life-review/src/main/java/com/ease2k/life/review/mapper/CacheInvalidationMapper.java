package com.ease2k.life.review.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 点评库缓存失效任务，与商铺写入共用事务。
 */
public interface CacheInvalidationMapper {
    /**
     * 提交后需要同时清理数据与回填资格。
     * @param id 任务编号
     * @param cacheKey 数据键
     * @param tokenKey 回填资格键
     */
    record Task(long id, String cacheKey, String tokenKey) {}

    /**
     * 记录尚未确认的失效操作。
     * @param key 数据键
     * @param token 回填资格键
     */
    @Insert("INSERT INTO review_cache_invalidation(cache_key,token_key) VALUES(#{key},#{token})")
    void enqueue(String key, String token);

    /**
     * 地理任务由商铺服务重放，不能把原位置当作 Redis 键删除。
     * @return 最早待确认的任务
     */
    @Select("SELECT id,cache_key AS cacheKey,token_key AS tokenKey FROM review_cache_invalidation WHERE cache_key != 'shop:geo:pending' ORDER BY id LIMIT 256")
    List<Task> pending();

    /**
     * 只确认已成功处理的任务。
     * @param ids 本批任务编号
     */
    void acknowledge(List<Long> ids);
}
