/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.employment.dto.ResumeRequest;
import com.employment.entity.Resume;
import com.employment.entity.ResumeAttachment;
import com.employment.entity.Student;
import com.employment.mapper.ResumeAttachmentMapper;
import com.employment.mapper.ResumeMapper;
import com.employment.mapper.StudentMapper;
import com.employment.vo.AttachmentVO;
import com.employment.vo.ResumeVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 简历服务：一人可保存多份简历，用 is_default=1 标记"默认对外使用"的那一份。
 *
 * 🎤 答辩可讲"默认对外"语义：投递/智能匹配/AI 诊断读的都是默认简历——
 * 学生可以维护多个版本（秋招、实习、研究院……），搭配多份 PDF 附件，
 * 而整条就业链路始终消费同一个"对外"版本，切换即全局生效。
 *
 * 兼容性说明：`GET /resumes/me` 与 `PUT /resumes/me` 保留为"操作默认简历"
 * （缺行自动建档），供投递前置校验、PC/M 端概览等旧调用方继续使用；
 * 新增的多简历 CRUD 走 `/resumes[/{id}]` 体系。
 */
@Service
@RequiredArgsConstructor
public class ResumeService {

    private final ResumeMapper resumeMapper;
    private final ResumeAttachmentMapper attachmentMapper;
    private final StudentMapper studentMapper;
    private final ResumeHistoryService history;

    public Student requireStudent(Long userId) {
        Student student = studentMapper.selectOne(
                new LambdaQueryWrapper<Student>().eq(Student::getUserId, userId));
        if (student == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "学生资料不存在");
        }
        return student;
    }

    /** 所有简历写入口先锁学生，锁顺序与投递一致。 */
    public Student lockStudent(Long userId) {
        Student student = studentMapper.selectOne(new LambdaQueryWrapper<Student>()
                .eq(Student::getUserId, userId).last("FOR UPDATE"));
        if (student == null) throw new BusinessException(ResultCode.NOT_FOUND, "学生资料不存在");
        return student;
    }

    /* ─────────── 默认简历：投递 / 匹配 / AI 等"对外"消费的入口 ─────────── */

    /** 取该生的默认简历；没有显式默认时回退到最新一份 */
    public Resume getDefault(Student student) {
        return resumeMapper.selectOne(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getStudentId, student.getId())
                .orderByDesc(Resume::getIsDefault)
                .orderByDesc(Resume::getCreateTime)
                .orderByDesc(Resume::getId)
                .last("LIMIT 1"));
    }

    /** 获取默认简历；完全没有简历时自动建一份空默认简历（上传附件 / ensureExists 兜底） */
    @Transactional(rollbackFor = Exception.class)
    public Resume getOrCreateDefault(Student student) {
        student = lockStudent(student.getUserId());
        Resume def = getDefault(student);
        if (def != null) {
            return def;
        }
        def = new Resume();
        def.setStudentId(student.getId());
        def.setTitle("我的简历");
        def.setIsDefault(1);
        def.setEducationJson("[]");
        def.setProjectJson("[]");
        def.setSkillJson("[]");
        def.setInternshipJson("[]");
        def.setCampusJson("[]");
        def.setCreateTime(LocalDateTime.now());
        resumeMapper.insert(def);
        history.append(def.getId(), "CREATE");
        return def;
    }

    /** 校验并返回属于该生的一份简历 */
    public Resume requireOwned(Long studentId, Long resumeId) {
        Resume resume = resumeMapper.selectOne(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getId, resumeId)
                .eq(Resume::getStudentId, studentId));
        if (resume == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "简历不存在");
        }
        return resume;
    }

    /* ─────────── 多简历 CRUD（新页面 /resumes 体系） ─────────── */

    /** 学生的全部简历（最新在前） */
    public List<ResumeVO> listByStudent(Long userId) {
        Student student = requireStudent(userId);
        List<Resume> resumes = resumeMapper.selectList(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getStudentId, student.getId())
                .orderByDesc(Resume::getIsDefault)
                .orderByDesc(Resume::getCreateTime)
                .orderByDesc(Resume::getId));
        return resumes.stream().map(this::toVO).toList();
    }

    /** 新建一份简历；第一份自动设为默认 */
    @Transactional(rollbackFor = Exception.class)
    public ResumeVO create(Long userId, ResumeRequest request) {
        Student student = lockStudent(userId);
        Long count = resumeMapper.selectCount(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getStudentId, student.getId()));
        Resume resume = new Resume();
        resume.setStudentId(student.getId());
        resume.setTitle(normalizeTitle(request.getTitle()));
        resume.setEducationJson(request.getEducationJson());
        resume.setProjectJson(normalizeJson(request.getProjectJson()));
        resume.setSkillJson(normalizeJson(request.getSkillJson()));
        copyProfile(request, resume);
        resume.setIsDefault(count != null && count == 0 ? 1 : 0);
        resume.setCreateTime(LocalDateTime.now());
        resumeMapper.insert(resume);
        history.append(resume.getId(), "CREATE");
        return toVO(resume);
    }

    /** 读取本人的一份简历 */
    public ResumeVO getById(Long userId, Long resumeId) {
        Student student = requireStudent(userId);
        return toVO(requireOwned(student.getId(), resumeId));
    }

    /** 保存/更新一份简历的结构化信息 */
    @Transactional(rollbackFor = Exception.class)
    public ResumeVO update(Long userId, Long resumeId, ResumeRequest request) {
        Student student = lockStudent(userId);
        Resume resume = requireOwned(student.getId(), resumeId);
        history.ensureBaseline(resume.getId());
        if (request.getTitle() != null) {
            resume.setTitle(normalizeTitle(request.getTitle()));
        }
        resume.setEducationJson(request.getEducationJson());
        resume.setProjectJson(normalizeJson(request.getProjectJson()));
        resume.setSkillJson(normalizeJson(request.getSkillJson()));
        copyProfile(request, resume);
        resumeMapper.updateById(resume);
        history.append(resume.getId(), "SAVE");
        return toVO(resume);
    }

    /** 设为默认对外使用（先把该生其他简历取消默认） */
    @Transactional(rollbackFor = Exception.class)
    public ResumeVO setDefault(Long userId, Long resumeId) {
        Student student = lockStudent(userId);
        requireOwned(student.getId(), resumeId);
        Resume update = new Resume();
        update.setIsDefault(0);
        resumeMapper.update(update, new LambdaUpdateWrapper<Resume>()
                .eq(Resume::getStudentId, student.getId())
                .ne(Resume::getId, resumeId));
        Resume target = requireOwned(student.getId(), resumeId);
        target.setIsDefault(1);
        resumeMapper.updateById(target);
        return toVO(target);
    }

    /** 删除一份简历（连同附件记录）。删除默认简历后自动把最新一份提升为默认 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long userId, Long resumeId) {
        Student student = lockStudent(userId);
        Resume resume = requireOwned(student.getId(), resumeId);
        history.ensureBaseline(resumeId);
        attachmentMapper.delete(new LambdaQueryWrapper<ResumeAttachment>()
                .eq(ResumeAttachment::getResumeId, resumeId));
        resumeMapper.deleteById(resumeId);
        if (Integer.valueOf(1).equals(resume.getIsDefault())) {
            promoteLatestDefault(student.getId());
        }
    }

    private void promoteLatestDefault(Long studentId) {
        Resume latest = resumeMapper.selectOne(new LambdaQueryWrapper<Resume>()
                .eq(Resume::getStudentId, studentId)
                .orderByDesc(Resume::getCreateTime)
                .orderByDesc(Resume::getId)
                .last("LIMIT 1"));
        if (latest != null) {
            latest.setIsDefault(1);
            resumeMapper.updateById(latest);
        }
    }

    /* ─────────── 旧接口（/me）：操作默认简历，供旧调用方使用 ─────────── */

    /** 学生查看自己的默认简历（缺行自动建空默认简历，兼容旧语义） */
    @Transactional(rollbackFor = Exception.class)
    public ResumeVO getMyResume(Long userId) {
        Student student = lockStudent(userId);
        return toVO(getOrCreateDefault(student));
    }

    /** 保存/更新默认简历（兼容旧调用方） */
    @Transactional(rollbackFor = Exception.class)
    public ResumeVO saveMyResume(Long userId, ResumeRequest request) {
        Student student = lockStudent(userId);
        Resume resume = getOrCreateDefault(student);
        history.ensureBaseline(resume.getId());
        if (request.getTitle() != null) {
            resume.setTitle(normalizeTitle(request.getTitle()));
        }
        resume.setEducationJson(request.getEducationJson());
        resume.setProjectJson(normalizeJson(request.getProjectJson()));
        resume.setSkillJson(normalizeJson(request.getSkillJson()));
        copyProfile(request, resume);
        resumeMapper.updateById(resume);
        history.append(resume.getId(), "SAVE");
        return toVO(resume);
    }

    public ResumeVO toVO(Resume resume) {
        List<ResumeAttachment> attachments = attachmentMapper.selectList(
                new LambdaQueryWrapper<ResumeAttachment>()
                        .eq(ResumeAttachment::getResumeId, resume.getId())
                        .orderByDesc(ResumeAttachment::getUploadTime));
        return ResumeVO.builder()
                .id(resume.getId())
                .studentId(resume.getStudentId())
                .title(resume.getTitle())
                .isDefault(resume.getIsDefault())
                .educationJson(resume.getEducationJson())
                .projectJson(resume.getProjectJson())
                .skillJson(resume.getSkillJson())
                .summary(resume.getSummary())
                .intention(resume.getIntention())
                .phone(resume.getPhone())
                .email(resume.getEmail())
                .city(resume.getCity())
                .github(resume.getGithub())
                .internshipJson(resume.getInternshipJson())
                .campusJson(resume.getCampusJson())
                .attachments(attachments.stream().map(ResumeService::toAttachmentVO).toList())
                .createTime(resume.getCreateTime())
                .updateTime(resume.getUpdateTime())
                .build();
    }

    public static AttachmentVO toAttachmentVO(ResumeAttachment attachment) {
        return AttachmentVO.builder()
                .id(attachment.getId())
                .resumeId(attachment.getResumeId())
                .fileName(attachment.getFileName())
                .downloadUrl("/api/v1/files/" + attachment.getId() + "/download")
                .fileSize(attachment.getFileSize())
                .uploadTime(attachment.getUploadTime())
                .build();
    }

    private String normalizeTitle(String title) {
        return (title == null || title.isBlank()) ? "我的简历" : title.trim();
    }

    private String normalizeJson(String json) {
        return (json == null || json.isBlank()) ? "[]" : json;
    }

    private void copyProfile(ResumeRequest request, Resume resume) {
        resume.setSummary(blankToNull(request.getSummary()));
        resume.setIntention(blankToNull(request.getIntention()));
        resume.setPhone(blankToNull(request.getPhone()));
        resume.setEmail(blankToNull(request.getEmail()));
        resume.setCity(blankToNull(request.getCity()));
        resume.setGithub(blankToNull(request.getGithub()));
        resume.setInternshipJson(normalizeJson(request.getInternshipJson()));
        resume.setCampusJson(normalizeJson(request.getCampusJson()));
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
