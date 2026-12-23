package com.ease2k.life.review.dto;

import lombok.Data;

import java.util.List;

/**
 * 滚动分页结果与下一页游标
 */
@Data
public class ScrollResult<T> {
    // 当前页记录
    private List<T> list;
    // 当前页最早的时间戳
    private Long minTime;
    // 相同时间戳下已读取的记录数
    private Integer offset;
    // 收件箱还有未扫描的记录，当前页可能因取关或删除而不足一页。
    private boolean hasMore;
}
