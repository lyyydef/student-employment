/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.employment.common.exception.BusinessException;
import com.employment.common.result.*;
import com.employment.entity.*;
import com.employment.mapper.*;
import com.employment.security.LoginUser;
import com.employment.vo.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.time.LocalDateTime;
import java.util.*;

/** 只追加历史，不提供更新/删除接口。调用写入前必须持有该学生的行锁。 */
@Service
@RequiredArgsConstructor
public class ResumeHistoryService {
    private final ResumeVersionMapper versions;
    private final ResumeMapper resumes;
    private final ResumeAttachmentMapper attachments;
    private final StudentMapper students;
    private final ObjectMapper json;

    @Transactional(propagation = Propagation.MANDATORY)
    public ResumeVersion append(Long resumeId, String reason) {
        Resume resume = resumes.selectById(resumeId);
        if (resume == null) throw new BusinessException(404, "简历不存在");
        ResumeVersion latest = latest(resumeId);
        var version = new ResumeVersion();
        version.setResumeId(resumeId);
        version.setStudentId(resume.getStudentId());
        version.setVersionNo(latest == null ? 1 : latest.getVersionNo() + 1);
        version.setReason(reason);
        version.setResumeJson(encode(resume));
        version.setAttachmentsJson(encode(attachments.selectList(new LambdaQueryWrapper<ResumeAttachment>()
                .eq(ResumeAttachment::getResumeId, resumeId).orderByDesc(ResumeAttachment::getUploadTime).orderByDesc(ResumeAttachment::getId))));
        version.setCapturedAt(LocalDateTime.now());
        versions.insert(version);
        return version;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void ensureBaseline(Long resumeId) {
        if (latest(resumeId) == null) {
            append(resumeId, "BASELINE");
        }
    }

    private ResumeVersion latest(Long resumeId) {
        return versions.selectOne(summaryFields().eq(ResumeVersion::getResumeId, resumeId)
                .orderByDesc(ResumeVersion::getVersionNo).last("LIMIT 1"));
    }

    private LambdaQueryWrapper<ResumeVersion> summaryFields() {
        return new LambdaQueryWrapper<ResumeVersion>()
                .select(ResumeVersion::getResumeId, ResumeVersion::getStudentId, ResumeVersion::getVersionNo,
                        ResumeVersion::getReason, ResumeVersion::getCapturedAt);
    }

    public ResumeVersion requireById(Long id) {
        ResumeVersion version = versions.selectById(id);
        if (version == null) throw new BusinessException(404, "简历版本不存在");
        return version;
    }

    private void requireOwner(Long studentId, LoginUser user) {
        if (user.isAdmin()) return;
        Student student = students.selectById(studentId);
        if (!user.isStudent() || student == null || !user.getUserId().equals(student.getUserId()))
            throw new BusinessException(403, "只能查看自己的简历历史");
    }

    public PageResult<ResumeVersionSummaryVO> list(Long resumeId, PageQuery query, LoginUser user) {
        ResumeVersion latest = latest(resumeId);
        if (latest != null) requireOwner(latest.getStudentId(), user);
        else {
            Resume resume = resumes.selectById(resumeId);
            if (resume == null) throw new BusinessException(404, "简历不存在");
            requireOwner(resume.getStudentId(), user);
        }
        Page<ResumeVersion> page = versions.selectPage(new Page<>(query.getPageNum(), query.getPageSize()),
                summaryFields().eq(ResumeVersion::getResumeId, resumeId).orderByDesc(ResumeVersion::getVersionNo));
        return PageResult.of(page.getRecords().stream().map(v -> new ResumeVersionSummaryVO(v.getResumeId(), v.getVersionNo(), v.getReason(), v.getCapturedAt())).toList(),
                page.getTotal(), page.getCurrent(), page.getSize());
    }

    public ResumeVersion requireOwnedVersion(Long resumeId, int number, LoginUser user) {
        ResumeVersion version = versions.selectOne(new LambdaQueryWrapper<ResumeVersion>()
                .eq(ResumeVersion::getResumeId, resumeId).eq(ResumeVersion::getVersionNo, number));
        if (version == null) throw new BusinessException(404, "简历版本不存在");
        requireOwner(version.getStudentId(), user);
        return version;
    }

    public List<ResumeAttachment> files(ResumeVersion version) {
        try { return json.readValue(version.getAttachmentsJson(), new TypeReference<List<ResumeAttachment>>() {}); }
        catch (Exception e) { throw new IllegalStateException("历史附件记录损坏", e); }
    }

    public ResumeAttachment requireFile(ResumeVersion version, Long attachmentId) {
        return files(version).stream().filter(a -> attachmentId.equals(a.getId())).findFirst()
                .orElseThrow(() -> new BusinessException(404, "该版本不包含此附件"));
    }

    public ResumeVersionVO toVO(ResumeVersion version, String downloadPrefix) {
        List<AttachmentVO> files = files(version).stream().map(a -> AttachmentVO.builder()
                .id(a.getId()).resumeId(version.getResumeId()).fileName(a.getFileName()).fileSize(a.getFileSize())
                .uploadTime(a.getUploadTime()).downloadUrl(downloadPrefix + a.getId() + "/download").build()).toList();
        return new ResumeVersionVO(version.getResumeId(), version.getVersionNo(), version.getReason(), version.getCapturedAt(),
                decode(version.getResumeJson(), Resume.class), files);
    }

    public String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception e) { throw new IllegalStateException("历史记录序列化失败", e); }
    }
    public <T> T decode(String value, Class<T> type) {
        try { return json.readValue(value, type); }
        catch (Exception e) { throw new IllegalStateException("历史记录损坏", e); }
    }
}
