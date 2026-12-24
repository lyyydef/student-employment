/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.common.result;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

/**
 * 统一分页请求参数：pageNum、pageSize、sortField、sortOrder、keyword
 */
@Data
@Schema(description = "分页查询参数")
public class PageQuery {

    @Min(value = 1, message = "pageNum 最小为 1")
    @Schema(description = "页码，从1开始", example = "1")
    private long pageNum = 1;

    @Min(value = 1, message = "pageSize 最小为 1")
    @Max(value = 100, message = "pageSize 最大为 100")
    @Schema(description = "每页条数", example = "10")
    private long pageSize = 10;

    /** 排序字段（白名单校验，防止 SQL 注入） */
    @Schema(description = "排序字段", example = "createTime")
    private String sortField;

    /** 排序方向：asc / desc */
    @Schema(description = "排序方向：asc / desc", example = "desc")
    private String sortOrder;

    /** 关键字搜索 */
    @Schema(description = "关键字搜索", example = "Java")
    private String keyword;
}