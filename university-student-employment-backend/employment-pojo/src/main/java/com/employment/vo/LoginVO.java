/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

/**
 * 登录/注册返回 VO（JWT 双 Token）
 */
@Data
@Builder
@Schema(description = "登录/注册返回")
public class LoginVO {

    @Schema(description = "Token 类型", example = "Bearer")
    private String tokenType;

    @Schema(description = "Access Token（2小时有效）")
    private String accessToken;

    @Schema(description = "Refresh Token（7天有效）")
    private String refreshToken;

    @Schema(description = "Access Token 有效期（秒）", example = "7200")
    private long expiresIn;

    @Schema(description = "当前用户信息")
    private UserVO user;
}