package com.ease2k.life.common.page;

/**
 * 从 1 开始的分页参数。调用方决定拒绝非法页码还是按首页查询。
 * @param page 页码
 * @param size 每页条数
 */
public record PageRequest(int page, int size) {
    /**
     * 在启动分页插件或执行查询前检查范围，错误提示由业务端提供。
     * @param maxSize 当前接口允许的最大页长
     * @return 页码、页长是否均合法
     */
    public boolean isValid(int maxSize) {
        return page > 0 && size > 0 && size <= maxSize;
    }

    /**
     * 点评兼容非正页码，严格分页接口先校验再计算。乘法前提升精度以免大页码溢出。
     * @return 从零开始的记录偏移量
     */
    public long offset() {
        return (Math.max(1, page) - 1L) * size;
    }
}
