package com.ease2k.life.takeout.context;

import com.ease2k.life.common.context.ThreadContext;
import com.ease2k.life.takeout.constant.MessageConstant;
import com.ease2k.life.takeout.exception.UserNotLoginException;

/**
 * 外卖请求的员工或顾客编号，与点评用户和门店上下文独立。
 */
public class BaseContext {

    public static ThreadLocal<Long> threadLocal = new ThreadLocal<>();

    /**
     * 绑定已认证的请求身份。
     * @param id 当前账号编号，空值解除绑定
     */
    public static void setCurrentId(Long id) {
        ThreadContext.bind(threadLocal, id);
    }

    /**
     * 查询当前线程的身份。
     * @return 账号编号，未登录时为空
     */
    public static Long getCurrentId() {
        return threadLocal.get();
    }

    /**
     * 读取需要登录的顾客身份。
     * @return 当前顾客编号
     * @throws UserNotLoginException 未绑定身份
     */
    public static Long requireCurrentId() {
        return requireCurrentId(MessageConstant.USER_NOT_LOGIN);
    }

    /**
     * 仅在上下文为空时使用对应端的未登录提示。
     * @param message 未登录提示
     * @return 当前账号编号
     * @throws UserNotLoginException 未绑定身份
     */
    public static Long requireCurrentId(String message) {
        Long id = getCurrentId();
        if (id == null) {
            throw new UserNotLoginException(message);
        }
        return id;
    }

    /**
     * 请求结束时清理身份，防止线程复用后串号。
     */
    public static void removeCurrentId() {
        threadLocal.remove();
    }

}
