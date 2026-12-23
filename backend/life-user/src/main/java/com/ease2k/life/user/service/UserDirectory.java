package com.ease2k.life.user.service;

import com.ease2k.life.user.dto.UserDTO;

import java.util.List;

/**
 * 内容业务通过公开资料和用户存在性查询访问用户中心。
 */
public interface UserDirectory {
    /**
     * 在调用方的点评事务内锁定当前用户。
     * @param id 当前用户编号
     * @return 是否锁定成功
     */
    boolean lockForFollow(Long id);

    /**
     * 判断关注目标是否存在。
     * @param id 目标用户编号
     * @return 用户是否存在
     */
    boolean existsById(Long id);

    /**
     * 批量读取公开字段，排序由笔记列表或点赞榜决定。
     * @param ids 去重后的用户编号
     * @return 仍存在的用户公开资料
     */
    List<UserDTO> profiles(List<Long> ids);
}
