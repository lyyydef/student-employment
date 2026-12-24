/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.entity.Job;
import com.employment.vo.JobTagVO;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class JobDiscovery {
    private static final Pattern REGEX_SPECIAL = Pattern.compile("[\\\\.^$|?*+()\\[\\]{}]");

    static final List<Tag> TAGS = List.of(
            role("frontend", "前端开发", "前端", "Web前端", "客户端前端"),
            role("backend", "后端开发", "后端", "服务端", "后台开发"),
            role("fullstack", "全栈开发", "全栈", "Full Stack"),
            role("mobile", "移动端开发", "移动端", "Android", "iOS", "小程序开发"),
            role("testing", "软件测试", "测试工程师", "测试开发", "质量保障"),
            role("data", "数据分析", "数据分析师", "商业分析", "数据运营"),
            role("data-engineering", "数据工程", "数据开发", "大数据开发", "数据仓库"),
            role("ai", "人工智能", "算法工程师", "机器学习", "深度学习", "AI工程师"),
            role("product", "产品经理", "产品助理", "产品专员"),
            role("design", "设计", "UI设计", "UX设计", "交互设计", "视觉设计"),
            role("operations", "运营", "内容运营", "用户运营", "活动运营"),
            role("marketing", "市场营销", "市场专员", "品牌推广"),
            role("finance", "财务会计", "会计", "财务", "审计"),
            role("embedded", "嵌入式", "嵌入式开发", "固件开发"),
            role("devops", "运维", "DevOps", "系统运维", "云运维"),
            skill("rust", "Rust"),
            skill("java", "Java"),
            skill("javascript", "JavaScript", "Java Script", "JS"),
            skill("typescript", "TypeScript", "Type Script", "TS"),
            skill("vue", "Vue", "Vue.js", "Vue2", "Vue3", "Vue 3"),
            skill("react", "React", "React.js", "ReactJS"),
            skill("angular", "Angular"),
            skill("nodejs", "Node.js", "NodeJS", "Node JS"),
            skill("python", "Python"),
            skill("spring-boot", "Spring Boot", "SpringBoot", "Spring-Boot"),
            skill("spring-cloud", "Spring Cloud", "SpringCloud"),
            skill("mysql", "MySQL"),
            skill("postgresql", "PostgreSQL", "Postgres"),
            skill("sql", "SQL"),
            skill("redis", "Redis"),
            skill("docker", "Docker"),
            skill("kubernetes", "Kubernetes", "K8s"),
            skill("linux", "Linux"),
            skill("git", "Git"),
            skill("go", "Go", "Golang"),
            skill("cpp", "C++", "CPP"),
            skill("csharp", "C#", "CSharp", "C Sharp"),
            skill("dotnet", ".NET", "Dotnet"),
            skill("css", "CSS", "CSS3"),
            skill("html", "HTML", "HTML5"),
            skill("figma", "Figma"),
            skill("excel", "Excel"),
            skill("spark", "Spark", "PySpark"),
            skill("kafka", "Kafka"),
            skill("pytorch", "PyTorch"),
            skill("tensorflow", "TensorFlow"),
            skill("selenium", "Selenium")
    );
    private static final Map<String, Tag> BY_KEY = TAGS.stream()
            .collect(Collectors.toUnmodifiableMap(tag -> tag.view().value(), Function.identity()));

    private JobDiscovery() {
    }

    record Tag(JobTagVO view, List<String> names, Pattern pattern) {
        boolean titleOnly() {
            return "ROLE".equals(view.type());
        }

        boolean suggests(String normalizedKeyword) {
            return names.stream().anyMatch(name -> name.contains(normalizedKeyword));
        }
    }

    static Tag byKey(String value) {
        return BY_KEY.get(value);
    }

    static Tag exact(String text) {
        String key = normalize(text);
        return TAGS.stream().filter(tag -> tag.names().contains(key)).findFirst().orElse(null);
    }

    static List<String> terms(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String query = Normalizer.normalize(text.strip(), Normalizer.Form.NFKC);
        if (exact(query) != null) {
            return List.of(query);
        }
        List<String> parts = Arrays.stream(query.split("[\\s,，]+"))
                .filter(part -> !part.isBlank()).distinct().toList();
        return parts.size() > 8 ? List.of(query) : parts;
    }

    static List<JobTagVO> tags(Job job) {
        String title = job.getTitle() == null ? "" : job.getTitle();
        String text = String.join(" ", title,
                job.getDescription() == null ? "" : job.getDescription(),
                job.getRequirement() == null ? "" : job.getRequirement());
        List<JobTagVO> tags = new ArrayList<>();
        for (Tag tag : TAGS) {
            if (tag.pattern().matcher(tag.titleOnly() ? title : text).find()) {
                tags.add(tag.view());
            }
        }
        String major = job.getMajor();
        if (major != null && !major.isBlank() && !List.of("不限", "专业不限", "无要求").contains(major.strip())) {
            tags.add(new JobTagVO("MAJOR", major.strip(), major));
        }
        return tags;
    }

    static String normalize(String text) {
        return Normalizer.normalize(text.strip(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    /** 搜索和评分使用同一份技能别名。非目录技能按字面匹配，拉丁字符使用词界。 */
    public static SkillTerm skillTerm(String text) {
        String term = normalize(text);
        Tag known = exact(term);
        if (known != null && "SKILL".equals(known.view().type())) {
            return new SkillTerm(known.view().value(), known.pattern());
        }
        String expression = Pattern.quote(term);
        if (term.chars().allMatch(ch -> ch < 128)) {
            expression = "(?<![A-Za-z0-9_+#])" + expression + "(?![A-Za-z0-9_+#])";
        }
        return new SkillTerm(term, Pattern.compile(expression, Pattern.CASE_INSENSITIVE));
    }

    public record SkillTerm(String key, Pattern pattern) { }

    static String escapeLike(String text) {
        return text.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static Tag role(String key, String label, String... aliases) {
        return tag("ROLE", key, label, aliases);
    }

    private static Tag skill(String key, String label, String... aliases) {
        return tag("SKILL", key, label, aliases);
    }

    private static Tag tag(String type, String key, String label, String... aliases) {
        List<String> names = new ArrayList<>();
        names.add(label);
        names.addAll(List.of(aliases));
        String expression = names.stream().map(name -> {
            String literal = REGEX_SPECIAL.matcher(name).replaceAll("\\\\$0");
            if (name.chars().allMatch(ch -> ch < 128)) {
                return "(^|[^A-Za-z0-9_+#])" + literal + "($|[^A-Za-z0-9_+#])";
            }
            return literal;
        }).collect(Collectors.joining("|", "(?:", ")"));
        names.add(key);
        return new Tag(new JobTagVO(type, label, key), names.stream().map(JobDiscovery::normalize).toList(),
                Pattern.compile(expression, Pattern.CASE_INSENSITIVE));
    }
}
