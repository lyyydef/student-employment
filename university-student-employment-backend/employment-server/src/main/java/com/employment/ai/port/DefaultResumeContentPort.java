/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.port;

import com.employment.service.ResumeService;
import com.employment.vo.ResumeVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link ResumeContentPort} 的默认实现：把结构化简历拼成给模型看的纯文本
 *
 * 🎤 答辩可讲：这一步是"自动带入结构化简历全文"的落点——
 * 前端调 /ai/resume/diagnosis **不传任何参数**，全文由后端自己读库拼接，
 * 既避免了长文本走一遍网络，也让"学生只能诊断自己的简历"成为天然约束。
 *
 * ⚠️ JSON 字段名是**不可控输入**：学生手填、种子脚本写入、历史数据
 *    可能用不同键名（实测 data.sql 用 education / description / role，
 *    而 API文档 示例用 degree / desc）。因此一律用 firstNonBlank 做兼容读取，
 *    缺字段就跳过——绝不能因为一个键名不对就让诊断功能整体不可用。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DefaultResumeContentPort implements ResumeContentPort {

    /** 给模型的简历文本上限（与 AiController 的二次裁断保持同一量级） */
    private static final int MAX_TEXT_LENGTH = 4000;

    private final ResumeService resumeService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public String loadText(Long userId, Long resumeId) {
        return loadText(userId, resumeId, true);
    }

    @Override
    public String loadAssistantText(Long userId) {
        return loadText(userId, null, false);
    }

    private String loadText(Long userId, Long resumeId, boolean includeContact) {
        if (userId == null) {
            return "";
        }
        ResumeVO resume;
        try {
            // resumeId 为空 → 默认对外简历；非空 → 指定简历（服务层会校验归属）
            resume = resumeId != null
                    ? resumeService.getById(userId, resumeId)
                    : resumeService.getMyResume(userId);
        } catch (RuntimeException e) {
            // 学生资料不存在等情况：返回空串 → 控制器给 400 引导文案，而不是 500
            log.warn("读取简历失败 userId={}: {}", userId, e.getMessage());
            return "";
        }
        if (resume == null) {
            return "";
        }

        StringBuilder text = new StringBuilder();
        appendLine(text, "【求职意向】", resume.getIntention());
        appendLine(text, "【个人简介】", resume.getSummary());
        if (includeContact) {
            appendContact(text, resume);
        }
        appendEducation(text, resume.getEducationJson());
        appendProjects(text, "【项目经历】", resume.getProjectJson());
        appendInternships(text, resume.getInternshipJson());
        appendSkills(text, resume.getSkillJson());
        appendCampus(text, resume.getCampusJson());

        String result = text.toString().trim();
        if (result.isEmpty()) {
            return "";
        }
        return result.length() <= MAX_TEXT_LENGTH ? result : result.substring(0, MAX_TEXT_LENGTH);
    }

    private void appendEducation(StringBuilder sb, String json) {
        List<String> lines = new ArrayList<>();
        for (JsonNode node : parseArray(json)) {
            String school = text(node, "school");
            String major = text(node, "major");
            String degree = firstNonBlank(text(node, "degree"), text(node, "education"));
            String period = joinPeriod(text(node, "startDate"), text(node, "endDate"));

            StringBuilder line = new StringBuilder();
            appendPart(line, school);
            appendPart(line, major);
            appendPart(line, degree);
            appendPart(line, period);
            if (!line.isEmpty()) {
                lines.add("· " + line);
            }
        }
        if (!lines.isEmpty()) {
            sb.append("【教育经历】\n").append(String.join("\n", lines)).append("\n\n");
        }
    }

    private void appendProjects(StringBuilder sb, String heading, String json) {
        List<String> lines = new ArrayList<>();
        for (JsonNode node : parseArray(json)) {
            String name = text(node, "name");
            String role = text(node, "role");
            String desc = firstNonBlank(text(node, "desc"), text(node, "description"));

            StringBuilder line = new StringBuilder();
            appendPart(line, name);
            appendPart(line, role);
            if (!line.isEmpty()) {
                line.append("：");
            }
            line.append(desc);
            String rendered = line.toString().trim();
            if (!rendered.isEmpty() && !rendered.equals("：")) {
                lines.add("· " + rendered);
            }
        }
        if (!lines.isEmpty()) {
            sb.append(heading).append('\n').append(String.join("\n", lines)).append("\n\n");
        }
    }

    private void appendInternships(StringBuilder sb, String json) {
        List<String> lines = new ArrayList<>();
        for (JsonNode node : parseArray(json)) {
            String company = firstNonBlank(text(node, "company"), text(node, "name"));
            String role = text(node, "role");
            String period = joinPeriod(text(node, "startDate"), text(node, "endDate"));
            String desc = firstNonBlank(text(node, "desc"), text(node, "description"));
            StringBuilder line = new StringBuilder();
            appendPart(line, company);
            appendPart(line, role);
            appendPart(line, period);
            if (!line.isEmpty()) {
                line.append("：");
            }
            line.append(desc);
            String rendered = line.toString().trim();
            if (!rendered.isEmpty() && !rendered.equals("：")) {
                lines.add("· " + rendered);
            }
        }
        if (!lines.isEmpty()) {
            sb.append("【实习经历】\n").append(String.join("\n", lines)).append("\n\n");
        }
    }

    private void appendCampus(StringBuilder sb, String json) {
        List<String> lines = new ArrayList<>();
        for (JsonNode node : parseArray(json)) {
            String value = node.isTextual()
                    ? node.asText("").trim()
                    : firstNonBlank(text(node, "name"), text(node, "desc"));
            if (!value.isEmpty()) {
                lines.add("· " + value);
            }
        }
        if (!lines.isEmpty()) {
            sb.append("【校园经历与证书】\n").append(String.join("\n", lines)).append("\n\n");
        }
    }

    private void appendContact(StringBuilder sb, ResumeVO resume) {
        StringBuilder line = new StringBuilder();
        appendPart(line, resume.getPhone());
        appendPart(line, resume.getEmail());
        appendPart(line, resume.getCity());
        appendPart(line, resume.getGithub());
        if (!line.isEmpty()) {
            sb.append("【联系方式】\n").append(line).append("\n\n");
        }
    }

    private void appendLine(StringBuilder sb, String heading, String value) {
        if (value != null && !value.isBlank()) {
            sb.append(heading).append('\n').append(value.trim()).append("\n\n");
        }
    }

    private void appendSkills(StringBuilder sb, String json) {
        List<String> skills = new ArrayList<>();
        JsonNode array = parseJson(json);
        if (array != null && array.isArray()) {
            array.forEach(item -> {
                String value = item.asText("").trim();
                if (!value.isEmpty()) {
                    skills.add(value);
                }
            });
        } else {
            // 容错：技能也可能是逗号分隔的纯文本
            String raw = json == null ? "" : json.replaceAll("[\\[\\]\"]", "");
            for (String piece : raw.split("[,，\\n]")) {
                String value = piece.trim();
                if (!value.isEmpty()) {
                    skills.add(value);
                }
            }
        }
        if (!skills.isEmpty()) {
            sb.append("【技能清单】\n").append(String.join("、", skills)).append("\n\n");
        }
    }

    /* ─────────────── 工具 ─────────────── */

    private JsonNode parseJson(String json) {
        if (json == null || json.isBlank() || "[]".equals(json.trim())) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (Exception e) {
            log.debug("简历 JSON 解析失败，已跳过：{}", json);
            return null;
        }
    }

    private List<JsonNode> parseArray(String json) {
        JsonNode node = parseJson(json);
        if (node == null || !node.isArray()) {
            return List.of();
        }
        List<JsonNode> list = new ArrayList<>();
        node.forEach(list::add);
        return list;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asText("").trim();
    }

    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate;
            }
        }
        return "";
    }

    private String joinPeriod(String start, String end) {
        if (start.isBlank() && end.isBlank()) {
            return "";
        }
        return start + "—" + end;
    }

    private void appendPart(StringBuilder sb, String part) {
        if (part == null || part.isBlank()) {
            return;
        }
        if (!sb.isEmpty()) {
            sb.append(' ');
        }
        sb.append(part);
    }
}
