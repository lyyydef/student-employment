/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 管理员发布公告请求
 */
@Data
@Schema(description = "公告请求")
public class AnnouncementRequest {

    @NotBlank(message = "公告标题不能为空")
    @Size(max = 200, message = "标题最长 200 字")
    @Schema(description = "公告标题", example = "关于2026届校园招聘的通知")
    private String title;

    @NotBlank(message = "公告内容不能为空")
    @Size(max = 10000, message = "内容最长 10000 字")
    @Schema(description = "公告内容", example = "2026届校园招聘将于9月25日正式启动...")
    private String content;
}