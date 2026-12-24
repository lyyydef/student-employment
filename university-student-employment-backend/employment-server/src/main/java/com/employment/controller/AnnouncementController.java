/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.result.Result;
import com.employment.service.AnnouncementService;
import com.employment.vo.AnnouncementVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公告接口：/api/v1/announcements（全员可见）
 */
@Tag(name = "公告", description = "平台公告浏览")
@Validated
@RestController
@RequestMapping("/api/v1/announcements")
@RequiredArgsConstructor
public class AnnouncementController {

    private final AnnouncementService announcementService;

    @Operation(summary = "公告列表（公开）")
    @GetMapping
    public Result<PageResult<AnnouncementVO>> page(@Parameter(description = "分页参数") @Valid PageQuery query) {
        return Result.ok(announcementService.page(query));
    }

    @Operation(summary = "公告详情（公开）")
    @GetMapping("/{id}")
    public Result<AnnouncementVO> detail(@Parameter(description = "公告ID", required = true)
                                         @PathVariable Long id) {
        return Result.ok(announcementService.detail(id));
    }
}