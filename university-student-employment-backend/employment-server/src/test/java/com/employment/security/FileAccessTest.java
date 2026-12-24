/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.security;

import com.employment.common.exception.GlobalExceptionHandler;
import com.employment.config.RateLimitInterceptor;
import com.employment.config.SecurityConfig;
import com.employment.config.StatisticsCacheEvictor;
import com.employment.config.WebMvcConfig;
import com.employment.controller.CompanyController;
import com.employment.controller.FileController;
import com.employment.controller.ResumeHistoryController;
import com.employment.service.ApplicationSnapshotService;
import com.employment.entity.*;
import com.employment.mapper.*;
import com.employment.service.FileService;
import com.employment.service.CompanyService;
import com.employment.service.CompanyQualityService;
import com.employment.service.NotificationOutboxService;
import com.employment.service.ResumeService;
import com.employment.service.ResumeHistoryService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Base64;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/** 覆盖安全过滤链、文件归属校验及授权预览。 */
@SpringJUnitWebConfig(FileAccessTest.Config.class)
class FileAccessTest {
    @TempDir static Path uploads;
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("employment.file.upload-dir", () -> uploads.toString());
    }

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, WebMvcConfig.class, FileController.class, FileService.class, ResumeHistoryController.class,
            CompanyController.class, CompanyService.class,
            GlobalExceptionHandler.class, JwtAuthenticationFilter.class,
            RestAccessDeniedHandler.class, RestAuthenticationEntryPoint.class})
    static class Config {
        @Bean ApplicationSnapshotService snapshots() { return mock(ApplicationSnapshotService.class); }
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
        @Bean JwtUtil jwtUtil() { return mock(JwtUtil.class); }
        @Bean TokenBlacklist tokenBlacklist() { return mock(TokenBlacklist.class); }
        @Bean SysUserMapper sysUserMapper() { return mock(SysUserMapper.class); }
        @Bean UserDetailsService userDetailsService() { return mock(UserDetailsService.class); }
        @Bean RateLimitInterceptor rateLimitInterceptor() { return mock(RateLimitInterceptor.class); }
        @Bean ResumeHistoryService history() { return mock(ResumeHistoryService.class); }
        @Bean ResumeService resumeService() { return mock(ResumeService.class); }
        @Bean ResumeMapper resumeMapper() { return mock(ResumeMapper.class); }
        @Bean ResumeAttachmentMapper attachments() { return mock(ResumeAttachmentMapper.class); }
        @Bean StudentMapper students() { return mock(StudentMapper.class); }
        @Bean CompanyMapper companies() { return mock(CompanyMapper.class); }
        @Bean CompanyQualityService companyQuality() { return mock(CompanyQualityService.class); }
        @Bean NotificationOutboxService notifications() { return mock(NotificationOutboxService.class); }
        @Bean StatisticsCacheEvictor statisticsCache() { return mock(StatisticsCacheEvictor.class); }
        @Bean JobMapper jobs() { return mock(JobMapper.class); }
        @Bean ApplicationMapper applications() { return mock(ApplicationMapper.class); }
    }

    @Autowired WebApplicationContext context;
    @Autowired ResumeMapper resumes;
    @Autowired ResumeAttachmentMapper attachments;
    @Autowired StudentMapper students;
    @Autowired CompanyMapper companies;
    @Autowired JobMapper jobs;
    @Autowired ApplicationMapper applications;
    @Autowired ObjectMapper objectMapper;
    private MockMvc mvc;

    @BeforeEach void setUp() throws Exception {
        reset(resumes, attachments, students, companies, jobs, applications);
        Files.createDirectories(uploads.resolve("resume"));
        Files.createDirectories(uploads.resolve("license"));
        Files.writeString(uploads.resolve("resume/private.pdf"), "private resume");
        Files.writeString(uploads.resolve("license/legacy.pdf"), "%PDF-1.7\nlegacy test document");
        when(companies.selectById(10L)).thenReturn(company(10L, 1L, "/uploads/license/legacy.pdf"));
        ResumeAttachment attachment = new ResumeAttachment();
        attachment.setId(1L);
        attachment.setResumeId(10L);
        attachment.setFileName("resume.pdf");
        attachment.setFilePath("resume/private.pdf");
        when(attachments.selectById(1L)).thenReturn(attachment);
        Resume resume = new Resume();
        resume.setId(10L);
        resume.setStudentId(100L);
        when(resumes.selectById(10L)).thenReturn(resume);
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test void anonymousCannotReadResumeByStaticPathOrDownloadApi() throws Exception {
        mvc.perform(get("/uploads/resume/private.pdf")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/files/1/download")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/applications/1/resume-snapshot")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/applications/1/resume-snapshot/attachments/1/download")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/resumes/1/versions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/resumes/1/versions/1")).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "COMPANY", "ADMIN"})
    void authenticatedUsersCannotBypassDownloadChecks(String role) throws Exception {
        mvc.perform(get("/uploads/resume/private.pdf").with(user(principal(role))))
                .andExpect(status().isForbidden());
    }

    @Test void filesHaveNoPublicPathAndOnlyOwnerAndAdministratorCanPreviewLegacyLicense() throws Exception {
        mvc.perform(get("/uploads/license/legacy.pdf")).andExpect(status().isUnauthorized());
        mvc.perform(head("/uploads/license/legacy.pdf")).andExpect(status().isUnauthorized());
        mvc.perform(get("/uploads/license/legacy.pdf").with(user(principal("ADMIN"))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/companies/10/license")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/companies/10/license").with(user(principal("STUDENT"))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/companies/10/license")
                        .with(user(new LoginUser(2L, "other", null, "COMPANY", true))))
                .andExpect(status().isForbidden());
        for (String role : List.of("COMPANY", "ADMIN")) {
            mvc.perform(get("/api/v1/companies/10/license").with(user(principal(role))))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                    .andExpect(content().string("%PDF-1.7\nlegacy test document"));
        }
    }

    @Test void ownedUploadsCanBeSubmittedButCannotBeClaimedByAnotherCompany() throws Exception {
        Company owner = company(10L, 1L, null);
        when(companies.selectOne(any())).thenReturn(owner);
        when(companies.updateById(any(Company.class))).thenReturn(1);
        byte[] png = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/p1sAAAAASUVORK5CYII=");
        String uploaded = mvc.perform(multipart("/api/v1/files/upload-license")
                        .file(new MockMultipartFile("file", "test.png", "image/png", png))
                        .with(user(principal("COMPANY"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String reference = objectMapper.readTree(uploaded).path("data").path("url").asText();
        String update = objectMapper.writeValueAsString(java.util.Map.of("companyName", "合成企业", "licenseUrl", reference));
        mvc.perform(put("/api/v1/companies/10").with(user(principal("COMPANY")))
                        .contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isOk());
        when(companies.selectById(10L)).thenReturn(owner);
        mvc.perform(get("/api/v1/companies/10/license").with(user(principal("COMPANY"))))
                .andExpect(status().isOk()).andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(png));

        when(companies.selectOne(any())).thenReturn(company(20L, 2L, null));
        mvc.perform(put("/api/v1/companies/20")
                        .with(user(new LoginUser(2L, "other", null, "COMPANY", true)))
                        .contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/v1/files/upload-license")
                        .file(new MockMultipartFile("file", "invalid.png", "image/png", "text".getBytes()))
                        .with(user(principal("COMPANY"))))
                .andExpect(status().isBadRequest());
    }

    @Test void licensePathCannotTraverseIntoResumes() throws Exception {
        mvc.perform(get("/uploads/license/../resume/private.pdf"))
                .andExpect(status().is4xxClientError());
    }

    @Test void ownerCanDownloadButAnotherStudentCannot() throws Exception {
        Student student = new Student();
        student.setId(100L);
        when(students.selectOne(any())).thenReturn(student);
        mvc.perform(get("/api/v1/files/1/download").with(user(principal("STUDENT"))))
                .andExpect(status().isOk()).andExpect(content().string("private resume"));
        student.setId(101L);
        mvc.perform(get("/api/v1/files/1/download").with(user(principal("STUDENT"))))
                .andExpect(status().isForbidden());
    }

    @Test void companiesMustUseSnapshotDownloadEvenIfTheyReceivedThisResume() throws Exception {
        mvc.perform(get("/api/v1/files/1/download").with(user(principal("COMPANY"))))
                .andExpect(status().isForbidden());
    }

    @Test void administratorCanUseAuditedDownloadEndpoint() throws Exception {
        mvc.perform(get("/api/v1/files/1/download").with(user(principal("ADMIN"))))
                .andExpect(status().isOk());
    }

    private LoginUser principal(String role) { return new LoginUser(1L, "test", null, role, true); }

    private Company company(Long id, Long userId, String licenseUrl) {
        Company company = new Company();
        company.setId(id);
        company.setUserId(userId);
        company.setCompanyName("合成企业");
        company.setAuditStatus("PENDING");
        company.setLicenseUrl(licenseUrl);
        return company;
    }
}
