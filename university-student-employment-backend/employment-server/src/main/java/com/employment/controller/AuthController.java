/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.Result;
import com.employment.dto.LoginRequest;
import com.employment.dto.RefreshRequest;
import com.employment.dto.RegisterRequest;
import com.employment.security.LoginUser;
import com.employment.service.AuthService;
import com.employment.vo.LoginVO;
import com.employment.vo.UserVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口：/api/v1/auth
 */
@Tag(name = "认证", description = "登录/注册/刷新Token/当前用户/登出")
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @Operation(summary = "登录", description = "三端（学生/企业/管理员）统一登录入口")
    @PostMapping("/login")
    public Result<LoginVO> login(@Parameter(description = "登录请求体", required = true)
                                 @Valid @RequestBody LoginRequest request) {
        return Result.ok(authService.login(request));
    }

    @Operation(summary = "注册", description = "仅开放学生/企业注册，管理员由 data.sql 预置")
    @PostMapping("/register")
    public Result<LoginVO> register(@Parameter(description = "注册请求体", required = true)
                                    @Valid @RequestBody RegisterRequest request) {
        return Result.ok(authService.register(request));
    }

    @Operation(summary = "刷新 Token", description = "Refresh Token（7天）换取新的双 Token")
    @PostMapping("/refresh")
    public Result<LoginVO> refresh(@Parameter(description = "刷新Token请求体", required = true)
                                   @Valid @RequestBody RefreshRequest request) {
        return Result.ok(authService.refresh(request));
    }

    @Operation(summary = "当前用户信息")
    @GetMapping("/me")
    public Result<UserVO> me(@Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(authService.currentUser(loginUser.getUserId()));
    }

    @Operation(summary = "登出", description = "使当前 Access Token 和 Refresh Token 均失效")
    @PostMapping("/logout")
    public Result<Void> logout(@Parameter(hidden = true)
                               @RequestHeader("Authorization") String authorization,
                               @RequestBody(required = false) RefreshRequest refreshRequest) {
        String accessToken = authorization.replace("Bearer ", "");
        String refreshToken = refreshRequest != null ? refreshRequest.getRefreshToken() : null;
        authService.logout(accessToken, refreshToken);
        return Result.ok();
    }
}