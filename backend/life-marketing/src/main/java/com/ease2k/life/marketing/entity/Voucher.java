package com.ease2k.life.marketing.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 优惠券
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("tb_voucher")
public class Voucher implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 主键
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    // 商铺 ID
    private Long shopId;

    // 代金券标题
    private String title;

    // 副标题
    private String subTitle;

    // 使用规则
    private String rules;

    // 支付金额，单位为分
    private Long payValue;

    // 抵扣金额，单位为分
    private Long actualValue;

    // 支付后可使用的天数
    private Integer validDays;

    // 优惠券类型，0 普通券，1 秒杀券
    private Integer type;

    // 上架状态，1 上架，2 下架，3 过期
    private Integer status;
    // 联合运行时门店具备到店核销资格。
    @TableField(exist = false)
    private Boolean tradable;

    // 当前用户是否已有该券订单
    @TableField(exist = false)
    private Boolean purchased;

    // 库存
    @TableField(exist = false)
    private Integer stock;

    // 生效时间
    @TableField(exist = false)
    private LocalDateTime beginTime;

    // 失效时间
    @TableField(exist = false)
    private LocalDateTime endTime;

    // 创建时间
    private LocalDateTime createTime;


    // 更新时间
    private LocalDateTime updateTime;


}
