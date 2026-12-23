package com.ease2k.life.takeout.result;

import com.ease2k.life.common.page.PageData;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * 封装分页查询结果
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class PageResult implements Serializable {

    private long total; //总记录数

    private List records; //当前页数据集合

    /**
     * 复用外卖既有响应结构，避免改变管理端与顾客端的字段名。
     * @param page 公共分页结果
     * @return 外卖分页数据
     */
    public static PageResult from(PageData<?> page) {
        return new PageResult(page.total(), page.records());
    }

}
