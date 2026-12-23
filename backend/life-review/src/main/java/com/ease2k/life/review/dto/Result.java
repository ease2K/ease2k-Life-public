package com.ease2k.life.review.dto;

import com.ease2k.life.common.page.PageData;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 接口统一响应
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class Result {
    // 请求是否成功
    private Boolean success;
    // 错误提示
    private String errorMsg;
    // 业务数据
    private Object data;
    // 总记录数
    private Long total;

    /**
     * 构建不含数据的成功响应
     * @return 成功响应
     */
    public static Result ok(){
        return new Result(true, null, null, null);
    }

    /**
     * 构建包含业务数据的成功响应
     * @param data 业务数据
     * @return 成功响应
     */
    public static Result ok(Object data){
        return new Result(true, null, data, null);
    }

    /**
     * 构建分页响应
     * @param data 当前页记录
     * @param total 总记录数
     * @return 分页响应
     */
    public static Result ok(List<?> data, Long total){
        return new Result(true, null, data, total);
    }

    /**
     * 把公共分页数据适配为点评的顶层 total 和 data。
     * @param page 已统计总数的分页结果
     * @return 点评分页响应
     */
    public static Result fromPage(PageData<?> page) {
        return ok(page.records(), page.total());
    }

    /**
     * 构建失败响应
     * @param errorMsg 错误提示
     * @return 失败响应
     */
    public static Result fail(String errorMsg){
        return new Result(false, errorMsg, null, null);
    }
}
