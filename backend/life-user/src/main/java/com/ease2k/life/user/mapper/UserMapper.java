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
     * 从点评主库校验令牌版本，封禁或用户已不存在时不授权。
     * @param id 点评用户编号
     * @return 有效版本，封禁或不存在时为空
     */
    @Select("SELECT review_revision FROM tb_user WHERE id=#{id} AND review_banned=0")
    Long activeRevision(long id);

    /**
     * 改密更新已持有账号行锁，在同一事务内确定待失效的版本键。
     * @param email 已验证的邮箱
     * @return 用户编号
     */
    @Select("SELECT id FROM tb_user WHERE email = #{email}")
    long idByEmail(@Param("email") String email);

    /**
     * 更新密码时原子递增点评版本，禁止旧会话续期
     * @param email 已验证的邮箱
     * @param hash 新密码摘要
     * @return 受影响的行数
     */
    @Update("UPDATE tb_user SET password = #{hash}, review_revision = review_revision + 1 WHERE email = #{email}")
    int updatePassword(@Param("email") String email, @Param("hash") String hash);
}
