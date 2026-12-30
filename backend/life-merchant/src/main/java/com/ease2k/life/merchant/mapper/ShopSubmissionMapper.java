package com.ease2k.life.merchant.mapper;

import com.ease2k.life.merchant.MerchantLifeShopService.OwnedShop;
import com.ease2k.life.merchant.ReviewCatalogService.Profile;
import com.ease2k.life.merchant.entity.Shop;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 申请审批和商铺归属均使用点评库事务。
 */
public interface ShopSubmissionMapper {
    /**
     * 保存申请快照，生成的申请编号回填到资料对象。
     * @param user 申请人
     * @param shop 已校验的资料
     */
    void submit(long user, Shop shop);

    /**
     * 保存独立商家的新申请，保留被驳回的快照。
     * @param merchant 独立商家编号
     * @param shop 已校验的资料
     */
    void submitMerchant(long merchant, Shop shop);

    /**
     * 只列出本人申请与已持有的商铺。
     * @param user 当前用户
     * @return 按时间倒序排列的店铺和申请
     */
    List<OwnedShop> mine(long user);

    /**
     * 锁定待审申请，避免重复建店。
     * @param id 申请编号
     * @return 顾客编号，独立商家返回零，申请不存在或已处理时为空
     */
    @Select("SELECT COALESCE(user_id,0) FROM tb_shop_submission WHERE id=#{id} AND state=2 FOR UPDATE")
    Long lockApplicant(long id);

    /**
     * 从已锁定的申请读取资料，审核人不能替换申请内容。
     * @param id 申请编号
     * @return 原始资料
     */
    @Select("SELECT name,type_id,images,city,area,address,x,y,avg_price,open_hours FROM tb_shop_submission WHERE id=#{id}")
    Profile profile(long id);

    /**
     * 记录审核结果和公开编号。
     * @param id 申请编号
     * @param state 目标状态
     * @param shop 正式商铺编号，驳回为空
     * @param reason 审核意见
     * @return 更新条数
     */
    @Update("UPDATE tb_shop_submission SET state=#{state},shop_id=#{shop},reason=#{reason} WHERE id=#{id} AND state=2")
    int finish(long id, int state, Long shop, String reason);

    /**
     * 通过审核后向申请人授予管理权。
     * @param user 申请人
     * @param shop 正式商铺编号
     */
    @Insert("INSERT INTO tb_shop_owner(shop_id,user_id) VALUES(#{shop},#{user})")
    void bind(long user, long shop);

    /**
     * 核实管理权，申请编号不能作为授权依据。
     * @param user 当前用户
     * @param shop 正式商铺编号
     * @return 是否持有
     */
    @Select("SELECT COUNT(*) FROM tb_shop_owner WHERE user_id=#{user} AND shop_id=#{shop}")
    boolean owns(long user, long shop);
}
