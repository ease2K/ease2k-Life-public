package com.ease2k.life.takeout.service.impl;

import com.ease2k.life.takeout.constant.PaginationMessageConstant;
import com.ease2k.life.takeout.exception.PaginationException;
import com.ease2k.life.common.page.PageRequest;

/**
 * 管理端列表统一在启动分页前校验参数。
 */
final class PageQuerySupport {
    private static final int MAX_PAGE_SIZE = 100;

    /**
     * 工具类禁止实例化。
     */
    private PageQuerySupport() {}

    /**
     * 缺失的基本类型参数为 0，和越界值一起拒绝。
     * @param page 从 1 开始的页码
     * @param pageSize 每页条数
     * @throws PaginationException 分页范围非法
     */
    static void validate(int page, int pageSize) {
        if (!new PageRequest(page, pageSize).isValid(MAX_PAGE_SIZE)) {
            throw new PaginationException(PaginationMessageConstant.INVALID.formatted(MAX_PAGE_SIZE));
        }
    }
}
