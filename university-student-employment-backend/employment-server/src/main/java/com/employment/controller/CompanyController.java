/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.Result;
import com.employment.dto.CompanyUpdateRequest;
import com.employment.entity.Company;
import com.employment.security.LoginUser;
import com.employment.service.CompanyQualityService;
import com.employment.service.CompanyService;
import com.employment.vo.CompanyQualityVO;
import com.employment.vo.CompanyVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 企业接口：/api/v1/companies（资料维护 + 驳回重提）
 */
@Tag(name = "企业", description = "企业资料查看/修改/重提审核")
@RestController
@RequestMapping("/api/v1/companies")
@RequiredArgsConstructor
public class CompanyController {

    private final CompanyService companyService;
    private final CompanyQualityService companyQualityService;

    public record PublicProfile(Long id, String companyName, String industry, String introduction,
                                String workplace, String perks) { }

    @GetMapping("/{id}/profile")
    public Result<PublicProfile> profile(@PathVariable Long id) {
        Company company = companyService.requireById(id);
        if (!"APPROVED".equals(company.getAuditStatus())) {
            throw new com.employment.common.exception.BusinessException(404, "企业主页暂未开放");
        }
        return Result.ok(new PublicProfile(id, company.getCompanyName(), company.getIndustry(),
                company.getIntroduction(), company.getWorkplace(), company.getPerks()));
    }

    @Operation(summary = "我的企业资料")
    @GetMapping("/me")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<CompanyVO> me(@Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        Company company = companyService.getByUserId(loginUser.getUserId());
        return Result.ok(toVO(company));
    }

    @Operation(summary = "本企业简历质量",
            description = "只统计未查看和专业不符。职位要求为空或“不限”时不计入专业不符；少于 3 条不给结论")
    @GetMapping("/me/quality")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<CompanyQualityVO> quality(@Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(companyQualityService.quality(loginUser.getUserId()));
    }

    @Operation(summary = "修改企业资料", description = "仅本企业可改。已通过后修改名称或执照会回到待审")
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<CompanyVO> update(@Parameter(description = "企业ID", required = true) @PathVariable Long id,
                                    @Parameter(description = "企业资料修改内容", required = true) @Valid @RequestBody CompanyUpdateRequest request,
                                    @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        Company current = companyService.getByUserId(loginUser.getUserId());
        if (!current.getId().equals(id)) {
            throw new com.employment.common.exception.BusinessException(403, "只能修改本企业资料");
        }
        Company company = companyService.update(loginUser.getUserId(), request);
        return Result.ok(toVO(company));
    }

    @Operation(summary = "预览企业营业执照", description = "仅企业本人和平台管理员可查看")
    @GetMapping("/{id}/license")
    @PreAuthorize("hasAnyRole('COMPANY', 'ADMIN')")
    public ResponseEntity<Resource> previewLicense(@PathVariable Long id,
                                                   @AuthenticationPrincipal LoginUser loginUser) {
        return companyService.previewLicense(id, loginUser);
    }

    @Operation(summary = "驳回后重提审核", description = "REJECTED -> PENDING（方案：PUT /api/v1/companies/{id}/resubmit）")
    @PutMapping("/{id}/resubmit")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<CompanyVO> resubmit(@Parameter(description = "企业ID", required = true) @PathVariable Long id,
                                      @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        Company current = companyService.getByUserId(loginUser.getUserId());
        if (!current.getId().equals(id)) {
            throw new com.employment.common.exception.BusinessException(403, "只能重提本企业审核");
        }
        Company company = companyService.resubmit(loginUser.getUserId());
        return Result.ok(toVO(company));
    }

    private CompanyVO toVO(Company company) {
        return CompanyVO.builder()
                .id(company.getId())
                .companyName(company.getCompanyName())
                .industry(company.getIndustry())
                .introduction(company.getIntroduction())
                .workplace(company.getWorkplace())
                .perks(company.getPerks())
                .licenseUrl(company.getLicenseUrl())
                .auditStatus(company.getAuditStatus())
                .rejectReason(company.getRejectReason())
                .build();
    }
}
