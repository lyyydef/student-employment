/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.entity.*;
import com.employment.common.exception.BusinessException;
import com.employment.common.result.PageQuery;
import com.employment.security.LoginUser;
import com.employment.vo.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

abstract class SnapshotHistorySupport extends DatabaseServiceFixture {
    LoginUser student() { return new LoginUser(1L,"student",null,"STUDENT",true); }
    LoginUser company() { return new LoginUser(3L,"company",null,"COMPANY",true); }
    LoginUser adminUser() { return new LoginUser(99L,"admin",null,"ADMIN",true); }
    MockMultipartFile pdf(String name) { return new MockMultipartFile("file", name, "application/pdf", ("%PDF-"+name).getBytes(StandardCharsets.UTF_8)); }
    long withContent(String value) {
        var r=request(); r.setSummary(value); r.setSkillJson("[\""+value+"\"]");
        return resumes.create(1L,r).getId();
    }
    void save(long id,String value) {
        var r=request(); r.setSummary(value); r.setSkillJson("[\""+value+"\"]"); resumes.update(1L,id,r);
    }
    void forbidden(Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(403));
    }
    void missing(Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(404));
    }

    @Test void snapshotAndCandidatePreviewSurviveEditsAndDeletion() throws Exception {
        long id=withContent("before");
        var first=files.uploadResumeAttachment(1L,id,pdf("first.pdf"));
        var second=files.uploadResumeAttachment(1L,id,pdf("second.pdf"));
        var app=applications.apply(1L,1L,id);
        save(id,"after");
        var later=files.uploadResumeAttachment(1L,id,pdf("later.pdf"));
        jdbc.update("UPDATE student SET real_name='changed' WHERE id=1");
        jdbc.update("UPDATE job SET title='changed' WHERE id=1");
        resumes.delete(1L,id);
        assertThat(count("SELECT COUNT(*) FROM resume")).isZero();
        assertThat(count("SELECT COUNT(*) FROM resume_attachment")).isZero();
        var frozen=snapshots.read(app.getId(),company());
        assertThat(frozen.snapshotAvailable()).isTrue();
        assertThat(frozen.version().resume().getSummary()).isEqualTo("before");
        assertThat(frozen.student().getRealName()).isNull();
        assertThat(frozen.job().getTitle()).isEqualTo("test");
        assertThat(frozen.version().attachments()).extracting(AttachmentVO::getId).containsExactly(second.getId(), first.getId());
        var file=snapshots.file(app.getId(),first.getId(),company());
        assertThat(new String(files.readStored(file.getFilePath(),file.getFileName()).getBody().getContentAsByteArray(),StandardCharsets.UTF_8))
                .isEqualTo("%PDF-first.pdf");
        missing(() -> snapshots.file(app.getId(),later.getId(),company()));
        var preview=applications.toCompanyVOList(List.of(app)).get(0);
        assertThat(preview.isSnapshotAvailable()).isTrue();
        assertThat(preview.getSummary()).isEqualTo("before");
        assertThat(preview.getJobTitle()).isEqualTo("test");
        assertThat(preview.getAttachment().getDownloadUrl()).contains("/resume-snapshot/attachments/");
        assertThat(preview.getAttachments()).extracting(AttachmentVO::getId).containsExactly(second.getId(), first.getId());
        assertThat(history.list(id,new PageQuery(),student()).getTotal()).isGreaterThanOrEqualTo(4);
    }

    @Test void onlyOwnerReceivingCompanyAndAdministratorCanReadSnapshot() {
        long id=create(); var app=applications.apply(1L,1L,id);
        assertThat(snapshots.read(app.getId(),student()).snapshotAvailable()).isTrue();
        assertThat(snapshots.read(app.getId(),company()).snapshotAvailable()).isTrue();
        assertThat(snapshots.read(app.getId(),adminUser()).snapshotAvailable()).isTrue();
        forbidden(() -> snapshots.read(app.getId(),new LoginUser(2L,"other",null,"STUDENT",true)));
        jdbc.update("INSERT INTO company(id,user_id,company_name) VALUES (2,4,'other')");
        forbidden(() -> snapshots.read(app.getId(),new LoginUser(4L,"other",null,"COMPANY",true)));
    }

    @Test
    void deletesOnlySelectedAttachmentAndPreservesTheSubmittedSnapshot() throws Exception {
        long resumeId = create();
        var removed = files.uploadResumeAttachment(1L, resumeId, pdf("same-name.pdf"));
        var kept = files.uploadResumeAttachment(1L, resumeId, pdf("same-name.pdf"));
        var application = applications.apply(1L, 1L, resumeId);

        missing(() -> files.deleteResumeAttachment(2L, removed.getId()));
        files.deleteResumeAttachment(1L, removed.getId());
        missing(() -> files.deleteResumeAttachment(1L, removed.getId()));
        missing(() -> files.download(removed.getId(), student()));
        assertThat(resumes.getById(1L, resumeId).getAttachments())
                .extracting(AttachmentVO::getId).containsExactly(kept.getId());

        var summary = history.list(resumeId, new PageQuery(), student()).getList().getFirst();
        assertThat(summary.reason()).isEqualTo("ATTACHMENT_REMOVED");
        var latest = history.requireOwnedVersion(resumeId, summary.versionNo(), student());
        assertThat(history.files(latest)).extracting(ResumeAttachment::getId).containsExactly(kept.getId());

        var snapshotFile = snapshots.file(application.getId(), removed.getId(), company());
        assertThat(files.readStored(snapshotFile.getFilePath(), snapshotFile.getFileName()).getBody().getContentAsByteArray())
                .isEqualTo("%PDF-same-name.pdf".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void versionWriteFailureRollsBackAttachmentDeletion() {
        long resumeId = create();
        var attachment = files.uploadResumeAttachment(1L, resumeId, pdf("rollback.pdf"));
        doThrow(new IllegalStateException("archive failed")).when(versions).insert(any(ResumeVersion.class));

        assertThatThrownBy(() -> files.deleteResumeAttachment(1L, attachment.getId()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(resumes.getById(1L, resumeId).getAttachments())
                .extracting(AttachmentVO::getId).containsExactly(attachment.getId());
    }

    @Test
    void createsResumeFromPdfWithoutStructuredContent() {
        var request = new com.employment.dto.ResumeRequest();
        request.setTitle("PDF resume");
        request.setEducationJson("[]");

        var resume = files.createResumeFromPdf(1L, request, pdf("resume.pdf"));

        assertThat(resume.getIsDefault()).isEqualTo(1);
        assertThat(resumes.getById(1L, resume.getId()).getAttachments())
                .extracting(AttachmentVO::getFileName).containsExactly("resume.pdf");
        assertThat(resumes.getById(1L, resume.getId()).getTitle()).isEqualTo("PDF resume");
    }

    @Test
    void rollsBackResumeAndFileIfNewAttachmentCannotBeArchived() throws Exception {
        var request = new com.employment.dto.ResumeRequest();
        request.setEducationJson("[]");
        doThrow(new IllegalStateException("archive failed")).when(versions).insert(
                argThat((ResumeVersion version) -> "ATTACHMENT".equals(version.getReason())));

        assertThatThrownBy(() -> files.createResumeFromPdf(1L, request, pdf("rollback.pdf")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(count("SELECT COUNT(*) FROM resume")).isZero();
        assertThat(count("SELECT COUNT(*) FROM resume_attachment")).isZero();
        try (var paths = java.nio.file.Files.walk(uploadDir)) {
            assertThat(paths.filter(java.nio.file.Files::isRegularFile).count()).isZero();
        }
    }

    @Test void companiesCannotReadOtherVersionsOrLaterLiveFiles() {
        long id=create(); var file=files.uploadResumeAttachment(1L,id,pdf("old.pdf"));
        applications.apply(1L,1L,id);
        forbidden(() -> history.requireOwnedVersion(id,1,company()));
        forbidden(() -> history.list(id,new PageQuery(),company()));
        forbidden(() -> files.download(file.getId(),company()));
        var later=files.uploadResumeAttachment(1L,id,pdf("new.pdf"));
        forbidden(() -> files.download(later.getId(),company()));
        assertThat(files.download(later.getId(),student()).getStatusCode().value()).isEqualTo(200);
    }

    @Test void versionEndpointsWorkAfterDeletionAndEnforceOwner() {
        long id=withContent("old"); save(id,"new"); resumes.delete(1L,id);
        assertThat(history.toVO(history.requireOwnedVersion(id,1,student()),"/test/").resume().getSummary()).isEqualTo("old");
        assertThat(history.toVO(history.requireOwnedVersion(id,2,adminUser()),"/test/").resume().getSummary()).isEqualTo("new");
        forbidden(() -> history.requireOwnedVersion(id,1,new LoginUser(2L,"other",null,"STUDENT",true)));
        missing(() -> history.requireOwnedVersion(id,99,student()));
        var q=new PageQuery(); q.setPageSize(1);
        var page=history.list(id,q,student());
        assertThat(page.getTotal()).isEqualTo(2);
        assertThat(page.getList()).hasSize(1);
        assertThat(page.getList().get(0).versionNo()).isEqualTo(2);
    }

    @Test void attachmentIdFromAnotherApplicationCannotBeSubstituted() {
        long id=create(); var a=files.uploadResumeAttachment(1L,id,pdf("a.pdf")); var app=applications.apply(1L,1L,id);
        long another=create(); var b=files.uploadResumeAttachment(1L,another,pdf("b.pdf")); applications.apply(1L,2L,another);
        missing(() -> snapshots.file(app.getId(),b.getId(),company()));
        assertThat(snapshots.file(app.getId(),a.getId(),student()).getId()).isEqualTo(a.getId());
    }

    @Test void legacyApplicationIsExplicitlyMissingNotBackfilledWithCurrentResume() {
        long id=withContent("current");
        jdbc.update("INSERT INTO application(id,student_id,job_id,resume_id) VALUES (123,1,1,?)",id);
        var result=snapshots.read(123L,company());
        assertThat(result.snapshotAvailable()).isFalse(); assertThat(result.version()).isNull();
        var legacy=session.getMapper(com.employment.mapper.ApplicationMapper.class).selectById(123L);
        var preview=applications.toCompanyVOList(List.of(legacy)).get(0);
        assertThat(preview.isSnapshotAvailable()).isFalse(); assertThat(preview.getSummary()).isNull(); assertThat(preview.getAttachment()).isNull();
        missing(() -> snapshots.file(123L,1L,company()));
        assertThat(count("SELECT COUNT(*) FROM application_snapshot")).isZero();
    }

    @Test void legacyResumeRecordsBaselineBeforeFirstEdit() {
        jdbc.update("INSERT INTO resume(id,student_id,is_default,summary) VALUES(100,1,1,'legacy')");
        save(100L,"edited");
        var first=history.requireOwnedVersion(100L,1,student());
        assertThat(first.getReason()).isEqualTo("BASELINE");
        assertThat(history.toVO(first,"/test/").resume().getSummary()).isEqualTo("legacy");
        assertThat(history.toVO(history.requireOwnedVersion(100L,2,student()),"/test/").resume().getSummary()).isEqualTo("edited");
    }

    @Test void archiveFailureRollsBackApplicationAndAudit() {
        create();
        doThrow(new IllegalStateException("archive failed")).when(versions).insert(any(ResumeVersion.class));
        assertThatThrownBy(() -> applications.apply(1L,1L)).isInstanceOf(IllegalStateException.class);
        assertThat(count("SELECT COUNT(*) FROM application")).isZero();
        assertThat(count("SELECT COUNT(*) FROM application_status_log")).isZero();
        assertThat(count("SELECT COUNT(*) FROM application_snapshot")).isZero();
        assertThat(count("SELECT COUNT(*) FROM resume_version")).isEqualTo(1);
    }

    @Test void snapshotFailureRollsBackNewArchiveAndApplication() {
        create(); jdbc.execute("DROP TABLE application_snapshot");
        assertThatThrownBy(() -> applications.apply(1L,1L)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThat(count("SELECT COUNT(*) FROM application")).isZero();
        assertThat(count("SELECT COUNT(*) FROM resume_version")).isEqualTo(1);
    }

    @Test void archiveFailureRollsBackResumeEdit() {
        long id=withContent("before");
        doThrow(new IllegalStateException("archive failed")).when(versions).insert(any(ResumeVersion.class));
        assertThatThrownBy(() -> save(id,"after")).isInstanceOf(IllegalStateException.class);
        assertThat(resumes.getById(1L,id).getSummary()).isEqualTo("before");
        assertThat(count("SELECT COUNT(*) FROM resume_version")).isEqualTo(1);
    }

    @Test void archiveFailureRollsBackNewAttachmentAndRemovesUploadedFile() throws Exception {
        long id = create();
        doThrow(new IllegalStateException("archive failed")).when(versions).insert(any(ResumeVersion.class));

        assertThatThrownBy(() -> files.uploadResumeAttachment(1L, id, pdf("rollback.pdf")))
                .isInstanceOf(IllegalStateException.class);

        assertThat(count("SELECT COUNT(*) FROM resume_attachment")).isZero();
        assertThat(count("SELECT COUNT(*) FROM resume_version")).isEqualTo(1);
        try (var paths = java.nio.file.Files.walk(uploadDir)) {
            assertThat(paths.filter(java.nio.file.Files::isRegularFile).count()).isZero();
        }
    }

    @Test void concurrentEditAndApplyProduceCompleteVersion() throws Exception {
        long id=withContent("before");
        assertThat(race(2,i -> { if(i==0) save(id,"after"); else applications.apply(1L,1L,id); return null; })).containsOnlyNulls();
        long app=jdbc.queryForObject("SELECT id FROM application",Long.class);
        var frozen=snapshots.read(app,company()).version().resume();
        assertThat(frozen.getSummary()).isIn("before","after");
        assertThat(frozen.getSkillJson()).isEqualTo("[\""+frozen.getSummary()+"\"]");
        assertThat(count("SELECT COUNT(DISTINCT version_no) FROM resume_version")).isEqualTo(count("SELECT COUNT(*) FROM resume_version"));
    }

    @Test void concurrentDeleteAndApplyNeverLeavesAnUnusableSnapshot() throws Exception {
        long id=withContent("before");
        var results=race(2,i -> { if(i==0) resumes.delete(1L,id); else applications.apply(1L,1L,id); return null; });
        assertThat(results.get(0)).isNull();
        if(results.get(1)==null) {
            long app=jdbc.queryForObject("SELECT id FROM application",Long.class);
            assertThat(snapshots.read(app,company()).version().resume().getSummary()).isEqualTo("before");
        } else {
            assertThat(results.get(1)).isInstanceOf(BusinessException.class);
            assertThat(count("SELECT COUNT(*) FROM application")).isZero();
            assertThat(count("SELECT COUNT(*) FROM application_snapshot")).isZero();
        }
    }

    @Test void responseNeverExposesStoragePath() throws Exception {
        long id=create(); files.uploadResumeAttachment(1L,id,pdf("a.pdf")); var app=applications.apply(1L,1L,id);
        var json=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        assertThat(json.writeValueAsString(snapshots.read(app.getId(),company())))
                .doesNotContain("filePath", uploadDir.toString()).contains("downloadUrl");
    }
    private org.springframework.test.web.servlet.MockMvc mvc(LoginUser user) {
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(user,null,user.getAuthorities()));
        var json=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        return org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
                new com.employment.controller.ResumeHistoryController(history,snapshots,files))
                .setControllerAdvice(new com.employment.common.exception.GlobalExceptionHandler())
                .setCustomArgumentResolvers(new org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver())
                .setMessageConverters(new org.springframework.http.converter.ResourceHttpMessageConverter(),
                        new org.springframework.http.converter.json.MappingJackson2HttpMessageConverter(json))
                .build();
    }
    @org.junit.jupiter.api.AfterEach void clearPrincipal() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    @Test void snapshotAndVersionHttpContractsAreReadableAndPaginated() throws Exception {
        long id=withContent("before"); var app=applications.apply(1L,1L,id);
        mvc(company()).perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/applications/"+app.getId()+"/resume-snapshot"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.snapshotAvailable").value(true))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.version.resume.summary").value("before"));
        mvc(student()).perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/resumes/"+id+"/versions?pageSize=1"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.total").value(2))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.list.length()").value(1));
        mvc(student()).perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/resumes/"+id+"/versions/1"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.data.resume.summary").value("before"));
        mvc(company()).perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/resumes/"+id+"/versions/1"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
    }

    @Test void historicalAttachmentHttpDownloadSurvivesResumeDeletion() throws Exception {
        long id=create(); var attachment=files.uploadResumeAttachment(1L,id,pdf("a.pdf")); var app=applications.apply(1L,1L,id);
        resumes.delete(1L,id);
        String path="/api/v1/applications/"+app.getId()+"/resume-snapshot/attachments/"+attachment.getId()+"/download";
        mvc(company()).perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().bytes("%PDF-a.pdf".getBytes(StandardCharsets.UTF_8)));
        mvc(new LoginUser(2L,"other",null,"STUDENT",true)).perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        mvc(student()).perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                "/api/v1/resumes/"+id+"/versions/2/attachments/"+attachment.getId()+"/download"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }

}
