/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.Result;
import com.employment.security.LoginUser;
import com.employment.service.AccountPasswordService;
import com.employment.service.AccountResetService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth/password")
@RequiredArgsConstructor
public class AccountPasswordController {
    private static final String PASSWORD_LENGTH = "新密码需为 6～32 位";
    private final AccountPasswordService passwords;
    private final AccountResetService resets;

    @PostMapping("/change")
    public Result<Void> change(@AuthenticationPrincipal LoginUser user, @Valid @RequestBody Change request) {
        passwords.change(user, request.currentPassword(), request.newPassword());
        return Result.ok();
    }

    @PostMapping("/request-reset")
    public Result<Void> requestReset(@Valid @RequestBody ResetRequest request) {
        resets.request(request.username().strip());
        return Result.ok();
    }

    @PostMapping("/reset")
    public Result<Void> reset(@Valid @RequestBody Reset request) {
        resets.reset(request.username().strip(), request.resetCode(), request.newPassword());
        return Result.ok();
    }

    @PostMapping("/reset-from-notification")
    public Result<Void> resetFromNotification(@AuthenticationPrincipal LoginUser user,
                                               @Valid @RequestBody NewPassword request) {
        resets.resetFromNotification(user, request.newPassword());
        return Result.ok();
    }

    @GetMapping("/reset-approval")
    public Result<Boolean> resetApproval(@AuthenticationPrincipal LoginUser user) {
        return Result.ok(resets.hasApproval(user));
    }

    public record Change(
            @NotBlank @Size(max = 72) String currentPassword,
            @NotBlank @Size(min = 6, max = 32, message = PASSWORD_LENGTH) String newPassword) { }

    public record ResetRequest(@NotBlank @Size(max = 50) String username) { }
    public record Reset(
            @NotBlank @Size(max = 50) String username,
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{32}", message = "请输入管理员提供的完整重置码") String resetCode,
            @NotBlank @Size(min = 6, max = 32, message = PASSWORD_LENGTH) String newPassword) { }
    public record NewPassword(@NotBlank @Size(min = 6, max = 32, message = PASSWORD_LENGTH) String newPassword) { }
}
