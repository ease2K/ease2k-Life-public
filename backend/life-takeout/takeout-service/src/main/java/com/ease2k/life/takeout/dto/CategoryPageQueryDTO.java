package com.ease2k.life.takeout.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 分类列表的请求参数，页码与页长在启动分页前校验。
 */
@Data
public class CategoryPageQueryDTO implements Serializable {

    //页码
    private int page;

    //每页记录数
    private int pageSize;

    //分类名称
    private String name;

    //分类类型 1菜品分类  2套餐分类
    private Integer type;

}
