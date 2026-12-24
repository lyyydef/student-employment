/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.help;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class HelpCatalog {
    private static final Set<String> CATALOG_QUESTIONS = Set.of("有什么功能", "有哪些功能",
            "功能有哪些", "啥功能", "能做什么", "可以做什么", "可以问什么", "功能入口", "功能清单", "帮助文档", "帮助中心");

    private final List<Section> sections;

    public HelpCatalog(ObjectMapper mapper) {
        try (var source = new ClassPathResource("help/site-help.json").getInputStream()) {
            sections = List.copyOf(mapper.readValue(source, new TypeReference<List<Section>>() {}));
        } catch (IOException e) {
            throw new IllegalStateException("无法加载网站帮助指南", e);
        }
    }

    public List<Section> sections() {
        return sections;
    }

    public List<Article> find(String role, String question, String previousQuestion) {
        String current = normalize(question);
        List<Article> available = visibleArticles(role).toList();
        List<Article> matches = ranked(available, current);
        if (matches.isEmpty() && (current.startsWith("那") || current.startsWith("还是")
                || current.contains("下一步") || current.equals("怎么办") || current.equals("在哪里"))) {
            return ranked(available, normalize(previousQuestion));
        }
        return matches;
    }

    public String overview(String role, String question) {
        String current = normalize(question);
        if (CATALOG_QUESTIONS.stream().noneMatch(current::contains)) {
            return "";
        }
        // A cross-role overview comes only from the same static public guide served by /api/v1/help.
        // It neither grants access to a page nor changes the role used for account-data lookups.
        String overviewArticle = null;
        if (current.contains("学生工作台") || current.contains("学生控制台") || current.contains("学生端")) {
            overviewArticle = "student-dashboard";
        } else if (current.contains("企业工作台") || current.contains("企业控制台") || current.contains("企业端")) {
            overviewArticle = "company-dashboard";
        }
        if (overviewArticle != null) {
            String id = overviewArticle;
            return sections.stream().flatMap(section -> section.articles().stream())
                    .filter(article -> article.id().equals(id)).map(Article::instructions).findFirst().orElse("");
        }
        return "帮助中心在网站页底，也可从 AI 助手面板顶部打开。当前可参考的内容有："
                + visibleArticles(role).map(Article::title).collect(Collectors.joining("、")) + "。";
    }

    private Stream<Article> visibleArticles(String role) {
        return sections.stream().flatMap(section -> switch (section.id()) {
            case "public" -> section.articles().stream();
            case "student" -> "STUDENT".equals(role) ? section.articles().stream() : Stream.empty();
            case "company" -> "COMPANY".equals(role) ? section.articles().stream() : Stream.empty();
            case "mobile" -> section.articles().stream().filter(article ->
                    "STUDENT".equals(role) || "mobile-navigation".equals(article.id()));
            default -> Stream.empty();
        });
    }

    private static List<Article> ranked(List<Article> articles, String question) {
        return articles.stream()
                .map(article -> new Match(article, article.score(question)))
                .filter(match -> match.score() > 0)
                .sorted(Comparator.comparingInt(Match::score).reversed())
                .limit(3).map(Match::article).toList();
    }

    private static String normalize(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[\\s？?。]+", "");
    }

    private record Match(Article article, int score) {}

    public record Section(String id, String title, List<Article> articles) {
        public Section {
            articles = List.copyOf(articles);
        }
    }

    public record Article(String id, String title, String entry, String desktop, String mobile,
                          List<String> keywords, List<String> steps, List<String> notes) {
        public Article {
            keywords = List.copyOf(keywords);
            steps = List.copyOf(steps);
            notes = List.copyOf(notes);
        }

        int score(String question) {
            return keywords.stream().map(HelpCatalog::normalize).filter(question::contains)
                    .mapToInt(term -> term.length() * term.length()).sum();
        }

        public String instructions() {
            StringBuilder text = new StringBuilder(title).append("\n入口：").append(entry);
            for (int i = 0; i < steps.size(); i++) {
                text.append("\n").append(i + 1).append(". ").append(steps.get(i));
            }
            notes.forEach(note -> text.append("\n").append(note));
            return text.toString();
        }
    }
}
