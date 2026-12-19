package com.ease2k.review.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.review.dto.UserDTO;
import com.ease2k.review.entity.Follow;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 用户关注数据访问接口
 */
public interface FollowMapper extends BaseMapper<Follow> {

    /**
     * 通过用户主键串行化同一账号的关注写入，兼容关系表没有唯一键的旧库
     * @param user 当前用户 ID
     * @return 锁定的用户 ID，用户已删除时为空
     */
    @Select("SELECT id FROM tb_user WHERE id = #{user} FOR UPDATE")
    Long lockUser(Long user);

    /**
     * 两份关注关系取交集，历史重复记录按用户去重
     * @param user 当前用户 ID
     * @param other 对方 ID
     * @return 共同关注的用户公开资料
     */
    @Select("""
            SELECT DISTINCT u.id, u.nick_name AS nickName, u.icon
            FROM tb_follow a JOIN tb_follow b ON a.follow_user_id = b.follow_user_id
            JOIN tb_user u ON u.id = a.follow_user_id
            WHERE a.user_id = #{user} AND b.user_id = #{other} ORDER BY u.id
            """)
    List<UserDTO> common(@Param("user") Long user, @Param("other") Long other);

    /**
     * 查询笔记发布时需要投递的粉丝
     * @param author 作者 ID
     * @return 去重的收件人 ID
     */
    @Select("SELECT DISTINCT user_id FROM tb_follow WHERE follow_user_id = #{author}")
    List<Long> fans(Long author);
}
