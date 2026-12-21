package com.ease2k.life.common.page;

import java.util.List;

/**
 * 分页查询的总量与本页记录，保留缓存中的字段名和行类型。
 * @param total 总记录数
 * @param records 当前页记录
 * @param <T> 单条记录类型
 */
public record PageData<T>(long total, List<T> records) {}
