/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.employment.common.exception.BusinessException;
import com.employment.entity.*;
import com.employment.mapper.*;
import com.employment.security.LoginUser;
import com.employment.vo.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ApplicationSnapshotService {
    private final ApplicationSnapshotMapper snapshots;
    private final ResumeVersionMapper versions;
    private final ApplicationMapper applications;
    private final StudentMapper students;
    private final CompanyMapper companies;
    private final JobMapper jobs;
    private final ResumeHistoryService history;

    @Transactional(propagation = Propagation.MANDATORY)
    public void capture(Application application, Student student, Job job) {
        // 每次投递重新取当前内容，亦兼容仅旧库有简历、尚无版本的情形。
        ResumeVersion version = history.append(application.getResumeId(), "APPLICATION");
        Company company = companies.selectById(job.getCompanyId());
        var snapshot = new ApplicationSnapshot();
        snapshot.setApplicationId(application.getId());
        snapshot.setStudentId(student.getId());
        snapshot.setCompanyId(job.getCompanyId());
        snapshot.setResumeVersionId(version.getId());
        snapshot.setStudentJson(history.encode(student));
        snapshot.setJobJson(history.encode(job));
        snapshot.setCompanyName(company == null ? null : company.getCompanyName());
        snapshot.setCapturedAt(LocalDateTime.now());
        snapshots.insert(snapshot);
    }

    public ApplicationSnapshot requireAccess(Long applicationId, LoginUser user) {
        Application application = applications.selectById(applicationId);
        if (application == null) throw new BusinessException(404, "投递记录不存在");
        ApplicationSnapshot snapshot = snapshots.selectById(applicationId);
        if (user.isAdmin()) return snapshot;
        if (user.isStudent()) {
            Student student = students.selectById(application.getStudentId());
            if (student != null && student.getUserId().equals(user.getUserId())) return snapshot;
        } else if (user.isCompany()) {
            Job job = snapshot == null ? jobs.selectById(application.getJobId()) : null;
            Long companyId = snapshot != null ? snapshot.getCompanyId() : job == null ? null : job.getCompanyId();
            Company company = companyId == null ? null : companies.selectById(companyId);
            if (company != null && company.getUserId().equals(user.getUserId())) return snapshot;
        }
        throw new BusinessException(403, "无权查看该投递快照");
    }

    public ApplicationSnapshotVO read(Long id, LoginUser user) {
        ApplicationSnapshot snapshot = requireAccess(id, user);
        return snapshot == null ? new ApplicationSnapshotVO(id, false, null, null, null, null, null)
                : toVO(snapshot, history.requireById(snapshot.getResumeVersionId()));
    }

    public ResumeAttachment file(Long applicationId, Long attachmentId, LoginUser user) {
        ApplicationSnapshot snapshot = requireAccess(applicationId, user);
        if (snapshot == null) throw new BusinessException(404, "此历史投递没有简历快照");
        return history.requireFile(history.requireById(snapshot.getResumeVersionId()), attachmentId);
    }

    /** 调用方必须已完成企业投递列表的归属过滤；按页批量查询，避免逐条查询。 */
    public Map<Long, ApplicationSnapshotVO> forApplications(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        List<ApplicationSnapshot> rows = snapshots.selectBatchIds(ids);
        if (rows.isEmpty()) return Map.of();
        Map<Long, ResumeVersion> versionMap = versions.selectBatchIds(rows.stream().map(ApplicationSnapshot::getResumeVersionId).distinct().toList())
                .stream().collect(Collectors.toMap(ResumeVersion::getId, v -> v));
        return rows.stream().collect(Collectors.toMap(ApplicationSnapshot::getApplicationId,
                s -> toVO(s, Objects.requireNonNull(versionMap.get(s.getResumeVersionId()), "快照版本不存在"))));
    }

    private ApplicationSnapshotVO toVO(ApplicationSnapshot s, ResumeVersion version) {
        return new ApplicationSnapshotVO(s.getApplicationId(), true, s.getCapturedAt(),
                history.toVO(version, "/api/v1/applications/" + s.getApplicationId() + "/resume-snapshot/attachments/"),
                history.decode(s.getStudentJson(), Student.class), history.decode(s.getJobJson(), Job.class), s.getCompanyName());
    }
}
