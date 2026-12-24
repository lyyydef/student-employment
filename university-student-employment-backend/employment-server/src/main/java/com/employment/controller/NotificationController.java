/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.result.Result;
import com.employment.security.LoginUser;
import com.employment.service.NotificationService;
import com.employment.vo.NotificationVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 站内通知接口：/api/v1/notifications（P0 落库，WebSocket 单向推送未读红点）
 */
@Tag(name = "站内通知", description = "通知列表/已读/未读数")
@Validated
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @Operation(summary = "我的通知列表", description = "onlyUnread=true 只看未读")
    @GetMapping
    public Result<PageResult<NotificationVO>> page(@Parameter(description = "分页参数") @Valid PageQuery query,
                                                   @Parameter(description = "仅查看未读") @RequestParam(required = false) Boolean onlyUnread,
                                                   @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(notificationService.page(loginUser.getUserId(), query, onlyUnread));
    }

    @Operation(summary = "未读数", description = "顶部红点数字")
    @GetMapping("/unread-count")
    public Result<Map<String, Long>> unreadCount(@Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(Map.of("unreadCount", notificationService.countUnread(loginUser.getUserId())));
    }

    @Operation(summary = "标记单条已读")
    @PutMapping("/{id}/read")
    public Result<Void> markRead(@Parameter(description = "通知ID", required = true) @PathVariable Long id,
                                 @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        notificationService.markRead(loginUser.getUserId(), id);
        return Result.ok();
    }

    @Operation(summary = "全部标记已读")
    @PutMapping("/read-all")
    public Result<Void> markAllRead(@Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        notificationService.markAllRead(loginUser.getUserId());
        return Result.ok();
    }
}