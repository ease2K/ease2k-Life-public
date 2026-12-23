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
     * 两份关注关系取交集，历史重复记录按用户去重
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
    @Select("SELECT DISTINCT user_id FROM tb_follow WHERE follow_user_id = #{author}")
    List<Long> fans(Long author);
}
