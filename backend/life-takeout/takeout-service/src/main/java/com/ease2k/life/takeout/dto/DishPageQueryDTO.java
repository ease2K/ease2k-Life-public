package com.ease2k.life.takeout.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 菜品列表的请求参数，页码与页长在启动分页前校验。
 */
@Data
public class DishPageQueryDTO implements Serializable {

    private int page;

    private int pageSize;

    private String name;

    //分类id
    private Integer categoryId;

    //状态 0表示禁用 1表示启用
    private Integer status;

}
