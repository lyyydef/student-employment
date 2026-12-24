/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai;

import com.employment.ai.config.AiProperties;
import com.employment.ai.dto.AiDtos.AiJob;
import com.employment.ai.gateway.AiException;
import com.employment.ai.gateway.AiGatewayService;
import com.employment.ai.gateway.AiProvider;
import com.employment.ai.gateway.MockProvider;
import com.employment.entity.ResumeAttachment;
import com.employment.entity.Student;
import com.employment.mapper.ResumeAttachmentMapper;
import com.employment.service.FileService;
import com.employment.service.ResumeService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ResumePdfFillServiceTest {
    @TempDir
    Path uploads;

    private final ResumeService resumes = mock(ResumeService.class);
    private final ResumeAttachmentMapper attachments = mock(ResumeAttachmentMapper.class);
    private final FileService files = mock(FileService.class);

    @BeforeEach
    void setUp() {
        var student = new Student();
        student.setId(2L);
        when(resumes.requireStudent(1L)).thenReturn(student);

        var attachment = new ResumeAttachment();
        attachment.setResumeId(3L);
        attachment.setFilePath("resume.pdf");
        when(attachments.selectById(4L)).thenReturn(attachment);
        when(files.resolve("resume.pdf")).thenReturn(uploads.resolve("resume.pdf"));
    }

    @Test
    void readablePdfReportsUnavailableWhenVendorFailsAndMockCannotFill() throws IOException {
        savePdf("Java developer");
        AiProvider vendor = vendor();
        when(vendor.stream(any())).thenReturn(Flux.error(new IllegalStateException("test provider offline")));

        assertThatThrownBy(() -> service(vendor, new MockProvider()).fill(1L, 4L))
                .isInstanceOfSatisfying(AiException.class, error -> {
                    assertThat(error.code()).isEqualTo(503);
                    assertThat(error.getMessage()).contains("没有可用的简历识别模型", "手动填写");
                });
    }

    @Test
    void pdfWithoutTextKeepsTheFileSpecificErrorEvenWithoutAConfiguredVendor() throws IOException {
        savePdf(null);

        assertThatThrownBy(() -> service(new MockProvider()).fill(1L, 4L))
                .isInstanceOfSatisfying(AiException.class, error -> {
                    assertThat(error.code()).isEqualTo(400);
                    assertThat(error.getMessage()).contains("抽不出文字");
                });
    }

    @Test
    void normalVendorResponseStillReturnsStructuredFields() throws IOException {
        savePdf("Java developer");
        AiProvider vendor = vendor();
        when(vendor.stream(any())).thenAnswer(invocation -> {
            AiJob job = invocation.getArgument(0);
            assertThat(job.messages().getLast().content()).contains("Java developer");
            return Flux.just("{\"intention\":\"Java developer\",\"skills\":[\"Java\"]}");
        });

        var result = service(vendor, new MockProvider()).fill(1L, 4L);
        assertThat(result.getProvider()).isEqualTo("GLM");
        assertThat(result.getIntention()).isEqualTo("Java developer");
        assertThat(result.getSkills()).containsExactly("Java");
    }

    private AiProvider vendor() {
        AiProvider vendor = mock(AiProvider.class);
        when(vendor.name()).thenReturn("GLM");
        when(vendor.enabled()).thenReturn(true);
        return vendor;
    }

    private ResumePdfFillService service(AiProvider... providers) {
        var gateway = new AiGatewayService(List.of(providers), new AiProperties());
        return new ResumePdfFillService(resumes, attachments, files, gateway, new ObjectMapper());
    }

    private void savePdf(String text) throws IOException {
        try (var document = new PDDocument()) {
            var page = new PDPage();
            document.addPage(page);
            if (text != null) {
                try (var content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(PDType1Font.HELVETICA, 12);
                    content.newLineAtOffset(50, 700);
                    content.showText(text);
                    content.endText();
                }
            }
            document.save(uploads.resolve("resume.pdf").toFile());
        }
    }
}
