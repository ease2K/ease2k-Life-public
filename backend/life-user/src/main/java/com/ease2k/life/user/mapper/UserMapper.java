package com.ease2k.life.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.ease2k.life.user.entity.User;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/**
 * 用户数据访问接口
 */
public interface UserMapper extends BaseMapper<User> {
    /**
     * 通过用户主键串行化同一账号的关注写入，兼容关系表没有唯一键的旧库
     * @param user 当前用户 ID
     * @return 锁定的用户 ID，用户已删除时为空
     */
    @Select("SELECT id FROM tb_user WHERE id = #{user} FOR UPDATE")
    Long lockUser(Long user);

    /**
     * 从点评主库校验令牌版本，封禁或用户已不存在时不授权。
     * @param id 点评用户编号
     * @return 有效版本，封禁或不存在时为空
     */
    @Select("SELECT review_revision FROM tb_user WHERE id=#{id} AND review_banned=0")
    Long activeRevision(long id);

    /**
     * 只更新已验证邮箱的密码摘要，不覆盖头像等个人资料
     * @param email 已验证的邮箱
     * @param hash 新密码摘要
     * @return 受影响的行数
     */
    @Update("UPDATE tb_user SET password = #{hash} WHERE email = #{email}")
    int updatePassword(@Param("email") String email, @Param("hash") String hash);
}
