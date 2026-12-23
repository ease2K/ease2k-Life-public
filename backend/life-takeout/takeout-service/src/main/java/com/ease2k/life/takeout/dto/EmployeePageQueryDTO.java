package com.ease2k.life.takeout.dto;

import lombok.Data;

import java.io.Serializable;

/**
 * 员工列表的请求参数，页码与页长在启动分页前校验。
 */
@Data
public class EmployeePageQueryDTO implements Serializable {

    //员工姓名
    private String name;

    //页码
    private int page;

    //每页显示记录数
    private int pageSize;

}
