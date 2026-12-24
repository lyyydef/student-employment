/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.result.Result;
import com.employment.entity.NotificationOutbox.Status;
import com.employment.security.LoginUser;
import com.employment.service.NotificationOutboxService;
import com.employment.vo.NotificationDeliveryVO;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/notification-deliveries")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminNotificationDeliveryController {
    private final NotificationOutboxService outbox;

    @Operation(summary = "查询通知投递记录")
    @GetMapping
    public Result<PageResult<NotificationDeliveryVO>> list(@Valid PageQuery query,
                                                          @RequestParam(required = false) Status status) {
        return Result.ok(outbox.page(query, status));
    }

    @Operation(summary = "将停止重试的通知重新排队")
    @PostMapping("/{id}/retry")
    public Result<NotificationDeliveryVO> retry(@PathVariable Long id,
                                               @AuthenticationPrincipal LoginUser operator) {
        return Result.ok(outbox.retry(id, operator.getUserId()));
    }
}
