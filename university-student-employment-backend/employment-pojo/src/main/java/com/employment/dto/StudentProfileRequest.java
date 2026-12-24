/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 学生修改本人资料。专业会直接影响匹配和同专业情报，所以不允许留空。
 */
@Data
@Schema(description = "学生资料修改")
public class StudentProfileRequest {

    @NotBlank(message = "姓名不能为空")
    @Size(max = 50, message = "姓名最长 50 字")
    @Schema(description = "真实姓名", example = "张三")
    private String realName;

    @NotBlank(message = "专业不能为空")
    @Size(max = 50, message = "专业最长 50 字")
    @Schema(description = "专业", example = "计算机科学与技术")
    private String major;

    @NotNull(message = "毕业年份不能为空")
    @Min(value = 2000, message = "毕业年份不合法")
    @Max(value = 2100, message = "毕业年份不合法")
    @Schema(description = "毕业年份", example = "2026")
    private Integer graduationYear;

    @NotBlank(message = "学历不能为空")
    @Size(max = 20, message = "学历最长 20 字")
    @Schema(description = "学历", example = "本科")
    private String education;
}
