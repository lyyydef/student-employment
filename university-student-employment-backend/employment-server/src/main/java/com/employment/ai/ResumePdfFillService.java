/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai;

import com.employment.ai.dto.AiDtos.AiJob;
import com.employment.ai.dto.AiDtos.AiScenario;
import com.employment.ai.dto.AiDtos.ChatMessage;
import com.employment.ai.gateway.AiException;
import com.employment.ai.gateway.AiGatewayService;
import com.employment.ai.prompt.PromptTemplates;
import com.employment.common.constant.ResultCode;
import com.employment.common.exception.BusinessException;
import com.employment.entity.ResumeAttachment;
import com.employment.entity.Student;
import com.employment.mapper.ResumeAttachmentMapper;
import com.employment.service.FileService;
import com.employment.service.ResumeService;
import com.employment.vo.ResumeFillVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 把学生自己的简历 PDF 抽成文字，再交给当前模型链整理成表单字段。
 * 抽不出文字的扫描件不拿去猜，避免填进编造内容。
 */
@Service
@RequiredArgsConstructor
public class ResumePdfFillService {

    private static final int MAX_TEXT = 6000;
    private static final Set<String> DEGREES = Set.of("专科", "本科", "硕士", "博士");

    private final ResumeService resumeService;
    private final ResumeAttachmentMapper attachmentMapper;
    private final FileService fileService;
    private final AiGatewayService gateway;
    private final ObjectMapper objectMapper;

    public ResumeFillVO fill(Long userId, Long attachmentId) {
        if (attachmentId == null) {
            throw new AiException(400, "请先选择一份 PDF 附件");
        }
        ResumeAttachment attachment = attachmentMapper.selectById(attachmentId);
        if (attachment == null) {
            throw new AiException(404, "附件不存在");
        }
        try {
            Student student = resumeService.requireStudent(userId);
            resumeService.requireOwned(student.getId(), attachment.getResumeId());
        } catch (BusinessException e) {
            throw asAiError(e);
        }

        String text = readPdf(fileService.resolve(attachment.getFilePath()));
        if (text.isBlank()) {
            throw new AiException(400, "这份 PDF 抽不出文字，像是扫描件。请换一份可选中文字的简历，或手动填写。");
        }

        AiGatewayService.Completion answer = gateway.complete(new AiJob(AiScenario.RESUME_FILL, List.of(
                PromptTemplates.resumeFillSystem(),
                new ChatMessage("user", cut(text)))));
        if (answer.provider().isBlank()) {
            throw new AiException(503, "当前没有可用的简历识别模型，AI 填入暂不可用。请稍后重试，或手动填写简历。");
        }
        ResumeFillVO parsed = parse(answer.text());
        parsed.setProvider(answer.provider());
        if (isEmpty(parsed)) {
            throw new AiException(400, "模型没有从这份 PDF 里识别出可填内容，请换一份文字更清楚的简历。");
        }
        return parsed;
    }

    private String readPdf(Path file) {
        if (!Files.isRegularFile(file)) {
            throw new AiException(404, "附件文件不存在或已被清理");
        }
        try (PDDocument document = PDDocument.load(file.toFile())) {
            if (document.isEncrypted()) {
                throw new AiException(400, "这份 PDF 有密码，无法分析");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            stripper.setStartPage(1);
            stripper.setEndPage(Math.min(document.getNumberOfPages(), 4));
            return stripper.getText(document).replace('\u0000', ' ').strip();
        } catch (IOException e) {
            throw new AiException(400, "PDF 读取失败，请确认文件没有损坏");
        }
    }

    private ResumeFillVO parse(String answer) {
        String json = sliceJson(answer);
        if (json.isBlank()) {
            return new ResumeFillVO();
        }
        try {
            JsonNode node = objectMapper.readTree(json);
            ResumeFillVO vo = new ResumeFillVO();
            vo.setTitle(clean(node.path("title").asText(""), 50));
            vo.setIntention(clean(node.path("intention").asText(""), 100));
            vo.setPhone(clean(node.path("phone").asText(""), 20));
            vo.setEmail(clean(node.path("email").asText(""), 100));
            vo.setCity(clean(node.path("city").asText(""), 50));
            vo.setGithub(clean(node.path("github").asText(""), 200));
            vo.setSummary(clean(node.path("summary").asText(""), 500));
            vo.setEducation(readEducation(node.path("education")));
            vo.setProjects(readProjects(node.path("projects")));
            vo.setInternships(readInternships(node.path("internships")));
            vo.setSkills(readSkills(node.path("skills")));
            vo.setCampus(readLines(node.path("campus"), 80, 12));
            return vo;
        } catch (Exception e) {
            return new ResumeFillVO();
        }
    }

    private List<ResumeFillVO.Education> readEducation(JsonNode node) {
        List<ResumeFillVO.Education> list = new ArrayList<>();
        if (!node.isArray()) {
            return list;
        }
        for (JsonNode item : node) {
            ResumeFillVO.Education row = new ResumeFillVO.Education();
            row.setSchool(clean(item.path("school").asText(""), 50));
            row.setMajor(clean(item.path("major").asText(""), 50));
            row.setDegree(degree(item.path("degree").asText("")));
            row.setStartDate(date(item.path("startDate").asText("")));
            row.setEndDate(date(item.path("endDate").asText("")));
            if (!row.getSchool().isBlank() || !row.getMajor().isBlank()) {
                list.add(row);
            }
            if (list.size() == 4) {
                break;
            }
        }
        return list;
    }

    private List<ResumeFillVO.Project> readProjects(JsonNode node) {
        List<ResumeFillVO.Project> list = new ArrayList<>();
        if (!node.isArray()) {
            return list;
        }
        for (JsonNode item : node) {
            ResumeFillVO.Project row = new ResumeFillVO.Project();
            row.setName(clean(item.path("name").asText(""), 50));
            row.setRole(clean(item.path("role").asText(""), 30));
            row.setDesc(clean(item.path("desc").asText(""), 300));
            row.setStartDate(date(item.path("startDate").asText("")));
            row.setEndDate(date(item.path("endDate").asText("")));
            if (!row.getName().isBlank() || !row.getDesc().isBlank()) {
                list.add(row);
            }
            if (list.size() == 6) {
                break;
            }
        }
        return list;
    }

    private List<ResumeFillVO.Experience> readInternships(JsonNode node) {
        List<ResumeFillVO.Experience> list = new ArrayList<>();
        if (!node.isArray()) {
            return list;
        }
        for (JsonNode item : node) {
            ResumeFillVO.Experience row = new ResumeFillVO.Experience();
            row.setCompany(clean(item.path("company").asText(""), 50));
            row.setRole(clean(item.path("role").asText(""), 30));
            row.setDesc(clean(item.path("desc").asText(""), 300));
            row.setStartDate(date(item.path("startDate").asText("")));
            row.setEndDate(date(item.path("endDate").asText("")));
            if (!row.getCompany().isBlank() || !row.getDesc().isBlank()) {
                list.add(row);
            }
            if (list.size() == 4) {
                break;
            }
        }
        return list;
    }

    private List<String> readSkills(JsonNode node) {
        List<String> list = new ArrayList<>();
        if (!node.isArray()) {
            return list;
        }
        for (JsonNode item : node) {
            for (String skill : splitSkill(item.asText(""))) {
                if (!list.contains(skill)) {
                    list.add(skill);
                }
                if (list.size() == 24) {
                    return list;
                }
            }
        }
        return list;
    }

    /** 模型常把「Java、Python、SQL」放进一个元素。能拆成短技能才保留，整句说明不硬塞进标签。 */
    private List<String> splitSkill(String raw) {
        String text = clean(raw, 120);
        if (text.isBlank()) {
            return List.of();
        }
        String[] parts = text.split("[、,，;；/|]");
        List<String> skills = new ArrayList<>();
        for (String part : parts) {
            String skill = part.replaceAll("^[\\s:：\\-]+|[\\s:：\\-]+$", "")
                    .replaceAll("[（(][^）)]*[）)]", "")
                    .strip();
            if (skill.length() >= 2 && skill.length() <= 24 && !skill.contains("熟悉") && !skill.contains("掌握")) {
                skills.add(skill);
            }
        }
        return skills;
    }

    private List<String> readLines(JsonNode node, int max, int limit) {
        List<String> list = new ArrayList<>();
        if (!node.isArray()) {
            return list;
        }
        for (JsonNode item : node) {
            String line = clean(item.asText(""), max);
            if (!line.isBlank() && !list.contains(line)) {
                list.add(line);
            }
            if (list.size() == limit) {
                break;
            }
        }
        return list;
    }

    private String degree(String raw) {
        String value = clean(raw, 10);
        if (value.contains("博士")) return "博士";
        if (value.contains("硕士") || value.contains("研究生")) return "硕士";
        if (value.contains("专科") || value.contains("大专")) return "专科";
        if (value.contains("本科") || value.contains("学士")) return "本科";
        return DEGREES.contains(value) ? value : "";
    }

    private String date(String raw) {
        String value = clean(raw, 10).replace('.', '-').replace('/', '-');
        if (value.matches("\\d{4}-\\d{2}")) {
            return value;
        }
        if (value.matches("\\d{4}")) {
            return value + "-09";
        }
        return "";
    }

    private String sliceJson(String answer) {
        int start = answer.indexOf('{');
        int end = answer.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return "";
        }
        return answer.substring(start, end + 1);
    }

    private String cut(String text) {
        String compact = text.replaceAll("[ \\t]{2,}", " ");
        return compact.length() <= MAX_TEXT ? compact : compact.substring(0, MAX_TEXT);
    }

    private String clean(String value, int max) {
        String text = value == null ? "" : value.replaceAll("\\s+", " ").strip();
        return text.length() <= max ? text : text.substring(0, max);
    }

    private boolean isEmpty(ResumeFillVO vo) {
        return vo.getTitle().isBlank()
                && vo.getIntention().isBlank()
                && vo.getSummary().isBlank()
                && vo.getEducation().isEmpty()
                && vo.getProjects().isEmpty()
                && vo.getInternships().isEmpty()
                && vo.getSkills().isEmpty()
                && vo.getCampus().isEmpty();
    }

    /** 所有权校验失败时，沿用简历服务已有的业务异常，不改成 500。 */
    public AiException asAiError(BusinessException e) {
        int code = e.getCode() == ResultCode.FORBIDDEN ? 403
                : e.getCode() == ResultCode.NOT_FOUND ? 404 : 400;
        return new AiException(code, e.getMessage());
    }
}
