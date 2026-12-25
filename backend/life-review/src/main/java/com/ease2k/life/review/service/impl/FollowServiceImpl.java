package com.ease2k.life.review.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.review.entity.Follow;
import com.ease2k.life.review.exception.FollowException;
import com.ease2k.life.review.mapper.FollowMapper;
import com.ease2k.life.user.service.UserDirectory;
import com.ease2k.life.review.service.FollowService;
import com.ease2k.life.user.utils.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.ease2k.life.review.constant.FollowMessageConstant.*;

/**
 * 用户关注服务实现
 */
@Service
@Qualifier("reviewTransactionManager")
@RequiredArgsConstructor
public class FollowServiceImpl extends ServiceImpl<FollowMapper, Follow> implements FollowService {
    private final UserDirectory users;

    /**
     * 设置关注状态，重复提交同一目标保持幂等
     * @param id 对方用户 ID
     * @param following 是否关注
     * @return 操作后的关注状态
     * @throws FollowException 自关注或用户不存在
     */
    @Override
    @Transactional("reviewTransactionManager")
    public boolean change(Long id, boolean following) {
        Long user = UserHolder.getUser().getId();
        if (user.equals(id)) throw new FollowException(SELF);
        if (!users.existsById(user)) throw new FollowException(MISSING);
        if (!following) {
            // 取关只校验发起人，允许清理已注销账号的关系。
            lambdaUpdate().eq(Follow::getUserId, user).eq(Follow::getFollowUserId, id).remove();
            return false;
        }
        if (!users.existsById(id)) throw new FollowException(MISSING);
        // 唯一键处理并发重复关注，无变化时影响行数可能为零，仍视为已关注。
        baseMapper.ensureFollowing(user, id);
        return true;
    }

    /**
     * 查询当前用户是否已关注对方
     * @param id 对方用户 ID
     * @return 当前关注状态
     */
    @Override
    public boolean isFollowing(Long id) {
        return lambdaQuery().eq(Follow::getUserId, UserHolder.getUser().getId())
                .eq(Follow::getFollowUserId, id).exists();
    }

    /**
     * 查询双方共同关注的用户
     * @param id 对方用户 ID
     * @return 共同关注的公开资料
     */
    @Override
    public List<UserDTO> common(Long id) {
        return baseMapper.common(UserHolder.getUser().getId(), id);
    }
}
