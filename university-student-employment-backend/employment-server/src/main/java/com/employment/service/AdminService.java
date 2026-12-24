/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.employment.common.constant.ResultCode;
import com.employment.common.enums.AuditStatus;
import com.employment.common.exception.BusinessException;
import com.employment.common.exception.OptimisticLockConflictException;
import com.employment.common.result.PageQuery;
import com.employment.config.StatisticsCacheEvictor;
import com.employment.common.result.PageResult;
import com.employment.common.util.PageUtils;
import com.employment.entity.Company;
import com.employment.entity.Notification.Kind;
import com.employment.entity.SysUser;
import com.employment.mapper.CompanyMapper;
import com.employment.mapper.SysUserMapper;
import com.employment.vo.CompanyVO;
import com.employment.vo.UserVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 管理员服务：企业资质审核、职位审核、用户封禁/解封、用户列表
 */
@Service
@RequiredArgsConstructor
public class AdminService {

    private final CompanyMapper companyMapper;
    private final SysUserMapper sysUserMapper;
    private final JobService jobService;
    private final CompanyService companyService;
    private final NotificationOutboxService notificationOutbox;
    /** 审核/封禁后主动失效看板缓存 */
    private final StatisticsCacheEvictor cacheEvictor;

    /**
     * 审核企业资质（用例 UC-05 同类）：PENDING -> APPROVED/REJECTED（驳回附理由）
     */
    @Transactional
    public void auditCompany(Long companyId, boolean approved, String reason, Long operatorId) {
        Company company = companyMapper.selectById(companyId);
        if (company == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "企业不存在");
        }
        if (!AuditStatus.PENDING.name().equals(company.getAuditStatus())) {
            throw new BusinessException(ResultCode.ILLEGAL_STATE, "该企业不在待审核状态");
        }
        if (!approved && (reason == null || reason.isBlank())) {
            throw new BusinessException("驳回企业必须填写理由");
        }
        company.setAuditStatus(approved ? AuditStatus.APPROVED.name() : AuditStatus.REJECTED.name());
        company.setRejectReason(approved ? null : reason);
        if (companyMapper.updateById(company) == 0) {
            throw new OptimisticLockConflictException("企业资料已被其他操作修改，请刷新后重试");
        }

        notificationOutbox.enqueue(company.getUserId(),
                approved ? "您的企业资质已通过审核，可以发布职位了"
                        : "您的企业资质被驳回，理由：" + reason);
        // 企业审核通过会改变看板的"入驻企业数"
        cacheEvictor.evictAll();
    }

    /**
     * 审核职位
     */
    public void auditJob(Long jobId, boolean approved, String reason, Long operatorId) {
        jobService.audit(jobId, approved, reason, operatorId);
    }

    /**
     * 企业列表（管理员）
     */
    public PageResult<CompanyVO> pageCompanies(PageQuery query, String auditStatus, String keyword) {
        return companyService.pageCompanies(query, auditStatus, keyword);
    }

    /**
     * 用户列表（管理员）
     */
    public PageResult<UserVO> pageUsers(PageQuery query, String roleKey, String keyword) {
        LambdaQueryWrapper<SysUser> wrapper = new LambdaQueryWrapper<SysUser>()
                .eq(roleKey != null && !roleKey.isBlank(), SysUser::getRoleKey, roleKey)
                .orderByAsc(SysUser::getId);
        if (keyword != null && !keyword.isBlank()) {
            String term = keyword.strip();
            wrapper.and(search -> search.like(SysUser::getUsername, term)
                    .or().apply("EXISTS (SELECT 1 FROM company c WHERE c.user_id = sys_user.id AND c.company_name LIKE {0})",
                            "%" + term + "%"));
        }
        Page<SysUser> page = sysUserMapper.selectPage(PageUtils.toPage(query), wrapper);
        List<Long> companyUsers = page.getRecords().stream().filter(u -> "COMPANY".equals(u.getRoleKey()))
                .map(SysUser::getId).toList();
        Map<Long, String> companyNames = companyUsers.isEmpty() ? Map.of() : companyMapper.selectList(
                new LambdaQueryWrapper<Company>().in(Company::getUserId, companyUsers)).stream()
                .filter(company -> company.getCompanyName() != null)
                .collect(Collectors.toMap(Company::getUserId, Company::getCompanyName));
        List<UserVO> list = page.getRecords().stream().map(u -> UserVO.builder()
                .id(u.getId())
                .username(u.getUsername())
                .roleKey(u.getRoleKey())
                .status(u.getStatus())
                .companyName(companyNames.get(u.getId()))
                .build()).toList();
        return PageResult.of(list, page.getTotal(), page.getCurrent(), page.getSize());
    }

    /**
     * 封禁/解封用户账号
     */
    @Transactional
    public void updateUserStatus(Long userId, Integer status, Long operatorId) {
        updateUsersStatus(List.of(userId), status, operatorId);
    }

    @Transactional
    public int updateUsersStatus(List<Long> userIds, Integer status, Long operatorId) {
        Set<Long> ids = Set.copyOf(userIds);
        if (ids.contains(operatorId)) {
            throw new BusinessException(ResultCode.BAD_REQUEST, "不能操作自己的账号");
        }
        List<SysUser> users = sysUserMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .in(SysUser::getId, ids)
                .orderByAsc(SysUser::getId)
                .last("FOR UPDATE"));
        if (users.size() != ids.size()) {
            throw new BusinessException(ResultCode.NOT_FOUND, "所选用户中有账号不存在，请刷新后重试");
        }
        if (users.stream().anyMatch(user -> "ADMIN".equals(user.getRoleKey()))) {
            throw new BusinessException(ResultCode.FORBIDDEN, "不能操作管理员账号");
        }

        List<SysUser> changed = users.stream().filter(user -> !Objects.equals(user.getStatus(), status)).toList();
        for (SysUser user : changed) {
            user.setStatus(status);
            sysUserMapper.updateById(user);
            notificationOutbox.enqueue(user.getId(),
                    status == 1 ? "您的账号已解封，可以正常使用平台" : "您的账号已被管理员封禁，如有疑问请联系管理员");
        }
        if (!changed.isEmpty()) cacheEvictor.evictAll();
        return changed.size();
    }
    @Transactional
    public void sendMessage(long userId, String content) {
        if (sysUserMapper.selectById(userId) == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "接收账号不存在");
        }
        notificationOutbox.enqueue(userId, content, Kind.ADMIN_MESSAGE);
    }
}
