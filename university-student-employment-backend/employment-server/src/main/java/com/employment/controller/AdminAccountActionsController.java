/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.result.Result;
import com.employment.entity.AccountResetRequest.Status;
import com.employment.security.LoginUser;
import com.employment.service.AccountResetService;
import com.employment.service.AdminService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminAccountActionsController {
    private final AdminService admin;
    private final AccountResetService resets;

    @PostMapping("/users/{id}/messages")
    public Result<Void> send(@PathVariable long id, @Valid @RequestBody Message request) {
        admin.sendMessage(id, request.content().strip());
        return Result.ok();
    }

    @GetMapping("/password-reset-requests")
    public Result<PageResult<AccountResetService.RequestView>> requests(
            @Valid PageQuery query, @RequestParam(required = false) Status status) {
        return Result.ok(resets.page(query, status));
    }

    @PostMapping("/password-reset-requests/{id}/decision")
    public Result<AccountResetService.Issued> decide(@PathVariable long id, @Valid @RequestBody Decision request,
                                                     @AuthenticationPrincipal LoginUser user) {
        return Result.ok(resets.decide(user, id, request.approved(), request.note(), request.currentPassword()));
    }

    public record Message(@NotBlank @Size(max = 500) String content) { }
    public record Decision(@NotNull Boolean approved, @NotBlank @Size(max = 200) String note,
                           @NotBlank @Size(max = 72) String currentPassword) { }
}
