/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 企业信息修改请求（驳回后修改资料 + 重提审核）
 */
@Data
@Schema(description = "企业信息修改请求")
public class CompanyUpdateRequest {

    @NotBlank(message = "企业名称不能为空")
    @Size(max = 100, message = "企业名称最长 100 字")
    @Schema(description = "企业名称", example = "某某科技有限公司")
    private String companyName;

    @Size(max = 50)
    private String industry;
    @Size(max = 1200)
    private String introduction;
    @Size(max = 500)
    private String workplace;
    @Size(max = 300)
    private String perks;

    @Size(max = 255, message = "营业执照路径过长")
    @Schema(description = "营业执照上传接口返回的文件引用", example = "/uploads/license/companies/42/abc123.jpg")
    private String licenseUrl;
}
