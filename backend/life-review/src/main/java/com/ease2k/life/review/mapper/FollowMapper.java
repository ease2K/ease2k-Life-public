package com.ease2k.life.review.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.review.entity.Follow;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 用户关注数据访问接口
 */
public interface FollowMapper extends BaseMapper<Follow> {

    /**
     * 按关注关系唯一键写入，重复请求保留原主键和首次关注时间。
     * @param user 发起关注的用户 ID
     * @param target 被关注的用户 ID
     */
    void ensureFollowing(@Param("user") Long user, @Param("target") Long target);

    /**
     * 两份关注关系取交集
     * @param user 当前用户 ID
     * @param other 对方 ID
     * @return 共同关注的用户公开资料
     */
    List<UserDTO> common(@Param("user") Long user, @Param("other") Long other);

    /**
     * 查询笔记发布时需要投递的粉丝
     * @param author 作者 ID
     * @return 去重的收件人 ID
     */
    @Select("SELECT user_id FROM tb_follow WHERE follow_user_id = #{author}")
    List<Long> fans(Long author);
}
