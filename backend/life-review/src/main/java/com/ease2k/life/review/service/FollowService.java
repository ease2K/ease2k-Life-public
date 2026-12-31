package com.ease2k.life.review.service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.review.entity.Follow;

import java.util.List;

/**
 * 用户关注服务接口
 */
public interface FollowService extends IService<Follow> {

    /**
     * 设置关注状态，重复提交同一目标保持幂等
     * @param id 对方用户 ID
     * @param following 是否关注
     * @return 操作后的关注状态
     * @throws com.ease2k.life.review.exception.FollowException 自关注、用户不存在或未能获取关系锁
     */
    boolean change(Long id, boolean following);

    /**
     * 查询当前用户是否已关注对方
     * @param id 对方用户 ID
     * @return 当前关注状态
     */
    boolean isFollowing(Long id);

    /**
     * 查询双方共同关注的用户
     * @param id 对方用户 ID
     * @return 共同关注的公开资料
     */
    List<UserDTO> common(Long id);
}
