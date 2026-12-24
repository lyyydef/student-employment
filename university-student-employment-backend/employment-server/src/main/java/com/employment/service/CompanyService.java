/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.employment.common.constant.ResultCode;
import com.employment.common.enums.AuditStatus;
import com.employment.common.exception.BusinessException;
import com.employment.common.exception.OptimisticLockConflictException;
import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.util.PageUtils;
import com.employment.dto.CompanyUpdateRequest;
import com.employment.config.StatisticsCacheEvictor;
import com.employment.entity.Company;
import com.employment.entity.SysUser;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.SysUserMapper;
import com.employment.security.LoginUser;
import com.employment.vo.CompanyVO;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 企业服务：资料维护、驳回重提、管理员审核列表
 */
@Service
@RequiredArgsConstructor
public class CompanyService {

    private final CompanyMapper companyMapper;
    private final SysUserMapper sysUserMapper;
    private final NotificationOutboxService notificationOutbox;
    private final StatisticsCacheEvictor cacheEvictor;
    private final FileService fileService;

    /**
     * 按登录用户获取企业资料
     */
    public Company getByUserId(Long userId) {
        Company company = companyMapper.selectOne(
                new LambdaQueryWrapper<Company>().eq(Company::getUserId, userId));
        if (company == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "企业资料不存在");
        }
        return company;
    }

    public Company requireById(Long id) {
        Company company = companyMapper.selectById(id);
        if (company == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "企业不存在");
        }
        return company;
    }

    public ResponseEntity<Resource> previewLicense(Long companyId, LoginUser viewer) {
        Company company = requireById(companyId);
        if (!viewer.isAdmin() && (!viewer.isCompany() || !viewer.getUserId().equals(company.getUserId()))) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权预览该企业的营业执照");
        }
        return fileService.readCompanyLicense(companyId, company.getLicenseUrl());
    }

    /**
     * 修改企业资料。已通过的企业改名称或执照后回到待审，避免审核通过后换名。
     */
    public Company update(Long userId, CompanyUpdateRequest request) {
        Company company = getByUserId(userId);
        boolean licenseChanged = request.getLicenseUrl() != null
                && !Objects.equals(request.getLicenseUrl(), company.getLicenseUrl());
        if (licenseChanged) {
            fileService.requireOwnedLicenseUpload(company.getId(), request.getLicenseUrl());
        }
        boolean identityChanged = !request.getCompanyName().equals(company.getCompanyName())
                || licenseChanged;
        company.setCompanyName(request.getCompanyName());
        if (request.getIndustry() != null) company.setIndustry(request.getIndustry().strip());
        if (request.getIntroduction() != null) company.setIntroduction(request.getIntroduction().strip());
        if (request.getWorkplace() != null) company.setWorkplace(request.getWorkplace().strip());
        if (request.getPerks() != null) company.setPerks(request.getPerks().strip());
        if (request.getLicenseUrl() != null) {
            company.setLicenseUrl(request.getLicenseUrl());
        }
        if (identityChanged && AuditStatus.APPROVED.name().equals(company.getAuditStatus())) {
            company.setAuditStatus(AuditStatus.PENDING.name());
            company.setRejectReason(null);
        }
        if (companyMapper.updateById(company) == 0) {
            throw new OptimisticLockConflictException("企业资料已被其他操作修改，请刷新后重试");
        }
        if (identityChanged) {
            cacheEvictor.evictAll();
        }
        return company;
    }

    /**
     * 驳回后重提审核：REJECTED -> PENDING（方案：PUT /api/v1/companies/{id}/resubmit）
     */
    @Transactional
    public Company resubmit(Long userId) {
        Company company = getByUserId(userId);
        if (!AuditStatus.REJECTED.name().equals(company.getAuditStatus())) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "当前状态无需重新提交审核");
        }
        company.setAuditStatus(AuditStatus.PENDING.name());
        company.setRejectReason(null);
        if (companyMapper.updateById(company) == 0) {
            throw new OptimisticLockConflictException("企业资料已被其他操作修改，请刷新后重试");
        }
        // 通知管理员
        List<SysUser> admins = sysUserMapper.selectList(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getRoleKey, "ADMIN"));
        admins.forEach(admin -> notificationOutbox.enqueue(admin.getId(),
                "企业《" + company.getCompanyName() + "》重新提交了资质审核，请及时处理"));
        return company;
    }

    /**
     * 管理员侧企业列表（可按审核状态过滤）
     */
    public PageResult<CompanyVO> pageCompanies(PageQuery query, String auditStatus, String keyword) {
        LambdaQueryWrapper<Company> wrapper = new LambdaQueryWrapper<Company>()
                .eq(auditStatus != null && !auditStatus.isBlank(), Company::getAuditStatus, auditStatus)
                .orderByDesc(Company::getId);
        if (keyword != null && !keyword.isBlank()) {
            String term = keyword.strip();
            wrapper.and(search -> search.like(Company::getCompanyName, term)
                    .or().apply("EXISTS (SELECT 1 FROM sys_user u WHERE u.id = company.user_id AND u.username LIKE {0})",
                            "%" + term + "%"));
        }
        Page<Company> page = companyMapper.selectPage(PageUtils.toPage(query), wrapper);

        Set<Long> userIds = page.getRecords().stream()
                .map(Company::getUserId)
                .collect(Collectors.toSet());
        Map<Long, SysUser> userMap = userIds.isEmpty() ? Map.of()
                : sysUserMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(SysUser::getId, Function.identity()));

        List<CompanyVO> list = page.getRecords().stream().map(company -> {
            SysUser user = userMap.get(company.getUserId());
            return CompanyVO.builder()
                    .id(company.getId())
                    .username(user == null ? null : user.getUsername())
                    .companyName(company.getCompanyName())
                    .industry(company.getIndustry())
                    .introduction(company.getIntroduction())
                    .workplace(company.getWorkplace())
                    .perks(company.getPerks())
                    .licenseUrl(company.getLicenseUrl())
                    .auditStatus(company.getAuditStatus())
                    .rejectReason(company.getRejectReason())
                    .build();
        }).toList();
        return PageResult.of(list, page.getTotal(), page.getCurrent(), page.getSize());
    }
}
