/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.Result;
import com.employment.security.LoginUser;
import com.employment.service.PhoneAuthService;
import com.employment.vo.LoginVO;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "手机号认证")
public class PhoneAuthController {

    private static final String PHONE = PhoneAuthService.PHONE_PATTERN;
    private static final String CODE = "[0-9]{6}";
    private static final String LOCAL_PREVIEW = "X-Campus-Local-Sms-Preview";

    private final PhoneAuthService service;

    @GetMapping("/login/options")
    public Result<LoginOptions> loginOptions() {
        return Result.ok(new LoginOptions(service.smsAvailable()));
    }

    @PostMapping("/login/password")
    public Result<LoginVO> accountPasswordLogin(@Valid @RequestBody AccountPassword request) {
        return Result.ok(service.accountPasswordLogin(request.account(), request.password()));
    }

    @PostMapping("/login/phone")
    public Result<LoginVO> passwordLogin(@Valid @RequestBody PhonePassword request) {
        return Result.ok(service.passwordLogin(request.phone(), request.password()));
    }

    @PostMapping("/login/sms/code")
    public Result<PhoneAuthService.Delivery> sendLoginCode(
            @Valid @RequestBody PhoneNumber request,
            @RequestHeader(name = LOCAL_PREVIEW, required = false) String localPreviewKey) {
        return Result.ok(service.sendLoginCode(request.phone(), localPreviewKey));
    }

    @PostMapping("/login/sms")
    public Result<LoginVO> smsLogin(@Valid @RequestBody PhoneCode request) {
        return Result.ok(service.smsLogin(request.phone(), request.code()));
    }

    @GetMapping("/phone")
    public Result<PhoneAuthService.Binding> binding(@AuthenticationPrincipal LoginUser user) {
        return Result.ok(service.binding(user.getUserId()));
    }

    @PostMapping("/phone/code")
    public Result<PhoneAuthService.Delivery> sendBindingCode(
            @AuthenticationPrincipal LoginUser user, @Valid @RequestBody PhoneNumber request,
            @RequestHeader(name = LOCAL_PREVIEW, required = false) String localPreviewKey) {
        return Result.ok(service.sendBindingCode(user.getUserId(), request.phone(), localPreviewKey));
    }

    @PostMapping("/phone/bind")
    public Result<PhoneAuthService.Binding> bind(@AuthenticationPrincipal LoginUser user,
                                                 @Valid @RequestBody BindPhone request) {
        return Result.ok(service.bind(user.getUserId(), request.phone(), request.code(), request.password()));
    }

    public record AccountPassword(
            @NotBlank @Size(max = 50) String account,
            @NotBlank @Size(max = 72) String password) { }

    public record LoginOptions(boolean smsAvailable) { }

    public record PhoneNumber(
            @NotBlank @Pattern(regexp = PHONE, message = "请输入有效的中国大陆手机号") String phone) { }

    public record PhonePassword(
            @NotBlank @Pattern(regexp = PHONE, message = "请输入有效的中国大陆手机号") String phone,
            @NotBlank @Size(max = 72) String password) { }

    public record PhoneCode(
            @NotBlank @Pattern(regexp = PHONE, message = "请输入有效的中国大陆手机号") String phone,
            @NotBlank @Pattern(regexp = CODE, message = "请输入 6 位验证码") String code) { }

    public record BindPhone(
            @NotBlank @Pattern(regexp = PHONE, message = "请输入有效的中国大陆手机号") String phone,
            @Pattern(regexp = CODE, message = "请输入 6 位验证码") String code,
            @NotBlank @Size(max = 72) String password) { }
}
