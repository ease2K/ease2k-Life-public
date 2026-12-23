package com.ease2k.life.user.utils;

import com.ease2k.life.common.context.ThreadContext;
import com.ease2k.life.user.dto.UserDTO;

/**
 * 当前请求线程的登录用户上下文
 */
public class UserHolder {
    // 仅在当前请求线程内保存登录用户。
    private static final ThreadLocal<UserDTO> tl = new ThreadLocal<>();

    /**
     * 保存当前线程的登录用户
     * @param user 用户信息
     */
    public static void saveUser(UserDTO user){
        ThreadContext.bind(tl, user);
    }

    /**
     * 获取当前线程的登录用户
     * @return 用户信息，未设置时返回 null
     */
    public static UserDTO getUser(){
        return tl.get();
    }

    /**
     * 清除当前线程的用户信息，避免线程复用时保留上一次请求的数据
     */
    public static void removeUser(){
        tl.remove();
    }
}
