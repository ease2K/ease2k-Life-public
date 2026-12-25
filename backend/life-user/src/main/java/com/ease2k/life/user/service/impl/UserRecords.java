package com.ease2k.life.user.service.impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.ease2k.life.user.dto.UserDTO;
import com.ease2k.life.user.entity.User;
import com.ease2k.life.user.mapper.UserMapper;
import com.ease2k.life.user.service.UserDirectory;

import java.util.List;

/**
 * 用户中心持有用户 Mapper，由点评适配器继承以兼容原有 IService 调用。
 */
public abstract class UserRecords extends ServiceImpl<UserMapper, User> implements UserDirectory {
    /**
     * 校验关注操作涉及的用户是否存在，避免返回账号私有资料。
     * @param id 目标用户编号
     * @return 是否存在该用户
     */
    @Override
    public boolean existsById(Long id) {
        return lambdaQuery().eq(User::getId, id).exists();
    }

    /**
     * 只查询昵称和头像，避免将邮箱等账号信息传给内容模块。
     * @param ids 用户编号
     * @return 公开资料，空请求不访问数据库
     */
    @Override
    public List<UserDTO> profiles(List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return lambdaQuery().select(User::getId, User::getNickName, User::getIcon)
                .in(User::getId, ids).list().stream().map(user -> {
                    UserDTO profile = new UserDTO();
                    profile.setId(user.getId());
                    profile.setNickName(user.getNickName());
                    profile.setIcon(user.getIcon());
                    return profile;
                }).toList();
    }
}
