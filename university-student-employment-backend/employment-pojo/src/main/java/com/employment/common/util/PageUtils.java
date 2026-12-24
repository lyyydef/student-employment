/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.common.util;

import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.employment.common.result.PageQuery;

import java.util.Map;

/**
 * 分页工具：统一分页参数转 MyBatis-Plus Page，排序字段白名单校验防注入
 */
public final class PageUtils {

    private PageUtils() {
    }

    public static <T> Page<T> toPage(PageQuery query) {
        return new Page<>(query.getPageNum(), query.getPageSize());
    }

    /**
     * @param whitelist 排序字段白名单：入参字段名 -> 数据库列名
     */
    public static void applySort(Page<?> page, PageQuery query, Map<String, String> whitelist) {
        if (query.getSortField() == null || query.getSortField().isBlank()) {
            return;
        }
        String column = whitelist.get(query.getSortField());
        if (column == null) {
            return; // 不在白名单内，忽略排序
        }
        boolean asc = !"desc".equalsIgnoreCase(query.getSortOrder());
        page.addOrder(asc ? OrderItem.asc(column) : OrderItem.desc(column));
    }
}
