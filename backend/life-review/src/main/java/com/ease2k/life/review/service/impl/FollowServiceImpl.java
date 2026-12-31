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
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.ease2k.life.review.utils.RedisConstants.FOLLOW_LOCK_KEY;
import static com.ease2k.life.review.constant.FollowMessageConstant.*;

/**
 * 用户关注服务实现
 */
@Slf4j
@Service
@Qualifier("reviewTransactionManager")
@RequiredArgsConstructor
public class FollowServiceImpl extends ServiceImpl<FollowMapper, Follow> implements FollowService {
    // 只限制排队时间，持锁期间由 Redisson 看门狗续期。
    private static final long LOCK_WAIT_SECONDS = 3;
    private final UserDirectory users;
    private final RedissonClient locks;
    private final TransactionTemplate reviewTransactionTemplate;

    /**
     * 设置关注状态，重复提交同一目标保持幂等
     * @param id 对方用户 ID
     * @param following 是否关注
     * @return 操作后的关注状态
     * @throws FollowException 自关注、用户不存在或未能获取关系锁
     */
    @Override
    public boolean change(Long id, boolean following) {
        Long user = UserHolder.getUser().getId();
        if (user.equals(id)) throw new FollowException(SELF);
        // 在开启事务前排队，避免热点关系占满数据库连接池。
        RLock lock = locks.getLock(FOLLOW_LOCK_KEY + user + ":" + id);
        try {
            if (!lock.tryLock(LOCK_WAIT_SECONDS, TimeUnit.SECONDS)) throw new FollowException(BUSY);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FollowException(BUSY);
        } catch (RedisException e) {
            log.warn("获取关注关系锁失败", e);
            throw new FollowException(BUSY);
        }

        AtomicBoolean registered = new AtomicBoolean();
        try {
            reviewTransactionTemplate.executeWithoutResult(status -> {
                // 加入外层事务时也要等到最终提交或回滚后才能解锁。
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    /**
                     * 在事务完成后释放当前线程持有的关系锁。
                     * @param completionStatus 事务完成状态
                     */
                    @Override
                    public void afterCompletion(int completionStatus) {
                        lock.unlock();
                    }
                });
                registered.set(true);
                writeRelation(user, id, following);
            });
            return following;
        } finally {
            // 事务启动或回调注册失败时，没有事务回调负责解锁。
            if (!registered.get()) lock.unlock();
        }
    }

    /**
     * 在关系锁和点评事务内校验用户并幂等写入。
     * @param user 发起人 ID
     * @param id 目标用户 ID
     * @param following 是否关注
     * @throws FollowException 需要校验的用户不存在
     */
    private void writeRelation(Long user, Long id, boolean following) {
        if (!users.existsById(user)) throw new FollowException(MISSING);
        if (!following) {
            // 取关只校验发起人，允许清理已注销账号的关系。
            lambdaUpdate().eq(Follow::getUserId, user).eq(Follow::getFollowUserId, id).remove();
            return;
        }
        if (!users.existsById(id)) throw new FollowException(MISSING);
        // 唯一键处理并发重复关注，无变化时影响行数可能为零，仍视为已关注。
        baseMapper.ensureFollowing(user, id);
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
