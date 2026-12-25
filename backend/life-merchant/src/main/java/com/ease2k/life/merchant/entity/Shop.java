package com.ease2k.life.merchant.entity;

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
 * 商铺信息
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("tb_shop")
public class Shop implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    // 主键
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    // 商铺名称
    private String name;

    // 商铺类型 ID
    private Long typeId;

    // 商铺图片路径，用逗号分隔
    private String images;

    // 城市名不带末尾的“市”，未标注时仅参与不限城市的查询
    private String city;

    // 商圈，例如陆家嘴
    private String area;

    // 地址
    private String address;

    // 经度
    private Double x;

    // 纬度
    private Double y;

    // 均价，取整数
    private Long avgPrice;

    // 销量
    private Integer sold;

    // 评论数量
    private Integer comments;

    // 评分按实际分值的 10 倍存储
    private Integer score;

    // 营业时间，例如 10:00-22:00
    private String openHours;

    // 创建时间
    private LocalDateTime createTime;

    // 更新时间
    private LocalDateTime updateTime;


    // 与商铺的距离
    @TableField(exist = false)
    private Double distance;
}
