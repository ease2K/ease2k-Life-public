package com.ease2k.life.merchant.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;

/**
 * 独立商家不创建顾客或外卖员工身份。
 */
public interface MerchantRegistrationMapper {
    /**
     * 创建凭据，账号唯一性由数据库保证。
     * @param username 商家登录名
     * @param hash 密码摘要
     * @param phone 联系电话
     */
    @Insert("INSERT INTO tb_merchant_account(username,password_hash,phone) VALUES(#{username},#{hash},#{phone})")
    void register(String username, String hash, String phone);

    /**
     * 按登录名查询商家编号。
     * @param username 登录名
     * @return 账号编号，不存在时为空
     */
    @Select("SELECT id FROM tb_merchant_account WHERE username=#{username}")
    Long find(String username);

    /**
     * 摘要仅用于登录验证，不进入资料对象。
     * @param id 商家编号
     * @return 密码摘要
     */
    @Select("SELECT password_hash FROM tb_merchant_account WHERE id=#{id}")
    String hash(long id);

    /**
     * 串行化同一账号的申请，避免同时提交不同店名。
     * @param id 商家编号
     * @return 锁定的编号
     */
    @Select("SELECT id FROM tb_merchant_account WHERE id=#{id} FOR UPDATE")
    Long lock(long id);

    /**
     * 读取最新申请，保留此前的驳回记录。
     * @param id 商家编号
     * @return 账号与申请状态
     */
    Application current(long id);

    /**
     * 归属仅由申请关联的账号和审批结果决定。
     * @param username 登录名
     * @param phone 联系电话
     * @param id 最新申请编号
     * @param state 未提交为负一，其余沿用店铺审核状态
     * @param reason 审核意见
     * @param shopId 通过后的店铺编号
     */
    record Application(String username, String phone, Long id, int state, String reason, Long shopId) {}

    /**
     * 平台按当前页的店铺批量读取正式归属，未通过的申请没有管理权。
     * @param shops 非空店铺编号列表
     * @return 已审核的独立商家
     */
    java.util.List<Identity> owners(java.util.List<Long> shops);

    /**
     * 仅向平台和本店本人展示真实账号，内部岗位标识不作为登录名。
     * @param shop 店铺编号
     * @param account 商家账号编号
     * @param username 商家登录名
     */
    record Identity(long shop, long account, String username) {
        /**
         * 固定前缀不属于平台允许创建的店长登录名，两种账号可以同名。
         * @return 只用于门店权限校验的内部标识
         */
        public String principal() {
            return "@life:" + account;
        }
    }
}
