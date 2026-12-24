/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本地密钥文件加载器（把 {@code secrets.toml} 注入为配置属性）
 *
 * 🎤 答辩可讲（为什么要有这个类）：
 *   密钥不该进 {@code application.yml}（那个文件会提交到 git），
 *   也不该强迫每个人去配环境变量或 IDEA Run Configuration——
 *   换台电脑、换个 IDE 就要重配一遍，很容易"代码没错但 AI 不工作"。
 *
 *   所以采用和 Python 项目里 {@code .streamlit/secrets.toml} 完全相同的思路：
 *   ① 真实密钥放在本地 {@code secrets.toml}，该文件被 {@code .gitignore} 排除；
 *   ② 仓库里只提交 {@code secrets.example.toml} 模板；
 *   ③ 应用**启动时自动读取**该文件并注入配置 —— 开箱即用，零手工配置。
 *
 * 实现要点（三个容易踩的坑）：
 *   1.【时机】用 {@link EnvironmentPostProcessor} 而不是 {@code @Component}：
 *      它在 **ApplicationContext 刷新之前**执行。若放到普通 Bean 里，
 *      数据源/其他自动配置可能已经先按空值解析完了占位符，等于没生效。
 *   2.【优先级】本文件的属性源**排在系统环境变量之后**：
 *      这样生产/CI 用真实环境变量注入时可以覆盖它，
 *      而本地开发不用配任何环境变量——两种场景都成立。
 *   3.【零依赖】手写了一个极简 TOML 读取，只支持本文件用到的子集
 *      （{@code [section]} + {@code key = "value"} 单行键值对）。
 *      不引入额外 TOML 库：为一个小配置文件拉一个依赖不划算，
 *      而且这个子集足以覆盖"密钥文件"这类扁平配置。
 *
 * 注意：**不做任何"找不到文件就报错"的处理** —— 没有密钥文件是合法状态
 * （AI 厂商视为未配置，降级链自动收敛到 Mock），保证"开箱即跑"。
 */
public class SecretsEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    /** 属性源名称（dsh 里可通过 /actuator/env 看到它，便于排查） */
    private static final String PROPERTY_SOURCE_NAME = "localSecretsToml";

    /**
     * 查找位置（按顺序，找到第一个就用）：支持从仓库根或模块目录启动，
     * 也支持 IDEA 默认工作目录不确定的情况。
     */
    private static final String[] CANDIDATES = {
            "secrets.toml",
            "employment-server/secrets.toml",
            "../secrets.toml",
            "config/secrets.toml",
    };

    /**
     * 工作区里的"明文密钥文件"（用户要求：密钥放在工作区里能直接看到）。
     *
     * 🎤 答辩可讲：为什么允许放工作区根：
     *   本项目是教学/毕设场景，把密钥放在**仓库之外的工作区**里，
     *   既方便查看与替换，又天然不在版本控制范围内
     *   （后端仓库根是 university-student-employment-backend，
     *     而文件在它的上一层 employment/），比"放进仓库再靠 .gitignore 兜底"更稳。
     *
     * ⚠️ 路径深度差异（踩过）：
     *   实际目录是 `employment/glm-keys.txt`，而运行目录是
     *   `employment/university-student-employment-backend/employment-server/`
     *   —— **中间隔了两级**，写 `../glm-keys.txt` 是找不到的。
     *   为了不再依赖"启动目录到底在哪一层"，这里改为**从当前目录逐级向上搜索**，
     *   同时保留精确相对路径作为快速命中。
     */
    private static final String[] WORKSPACE_KEY_FILES = {
            "../glm-keys.txt",
            "../../glm-keys.txt",
            "../../../glm-keys.txt",
            "glm-keys.txt",
            "../secrets.txt",
            "../../secrets.txt",
    };

    /** 逐级向上搜索时最多回溯的层数（够覆盖 工作区/仓库/模块 三级） */
    private static final int MAX_ASCENT = 4;

    /** 允许写入的键白名单前缀：避免密钥文件被滥用成"任意配置注入"通道 */
    private static final List<String> ALLOWED_PREFIXES = List.of("AI_");

    /** 裸值密钥文件（单行 Key）默认映射到的属性名 */
    private static final String DEFAULT_LOOSE_KEY = "AI_GLM_KEY";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, String> flat = new LinkedHashMap<>();

        // ① 主来源：secrets.toml（结构化，推荐）
        Path toml = locate();
        if (toml != null) {
            flat.putAll(parseTomlSubset(toml));
        }

        // ② 补充来源：工作区里的明文密钥文件（如 glm-keys.txt）
        Path loose = locateLoose();
        if (loose != null) {
            // 不覆盖 secrets.toml 里已给出的值
            parseLooseKeyFile(loose).forEach(flat::putIfAbsent);
        }

        if (flat.isEmpty()) {
            return;
        }

        Map<String, Object> resolved = new LinkedHashMap<>();
        List<String> loaded = new ArrayList<>();
        for (Map.Entry<String, String> e : flat.entrySet()) {
            String key = e.getKey();
            String value = e.getValue();
            if (value == null || value.isBlank()) {
                continue; // 模板里的空串视为"未配置"
            }
            if (ALLOWED_PREFIXES.stream().noneMatch(key::startsWith)) {
                continue; // 白名单之外忽略，防止误把其他配置塞进来
            }
            // 真实环境变量优先
            if (environment.getSystemEnvironment().containsKey(key)
                    || environment.getProperty(key) != null) {
                loaded.add(key + "(已由环境变量提供，保留环境变量值)");
                continue;
            }
            resolved.put(key, value);
            loaded.add(key);
        }

        if (resolved.isEmpty()) {
            if (!loaded.isEmpty()) {
                System.out.println("[secrets] 密钥已由环境变量提供，未覆盖：" + loaded);
            }
            return;
        }

        // addLast：保证排在 systemEnvironment 之后（可被真实环境变量覆盖）
        PropertySource<?> ps = new MapPropertySource(PROPERTY_SOURCE_NAME, resolved);
        environment.getPropertySources().addLast(ps);

        StringBuilder from = new StringBuilder();
        if (toml != null) {
            from.append(toml.toAbsolutePath());
        }
        if (loose != null) {
            if (from.length() > 0) {
                from.append(" + ");
            }
            from.append(loose.toAbsolutePath());
        }
        System.out.println("[secrets] 已加载本地密钥: " + from
                + " -> " + String.join(", ", loaded)
                + "（无需设置环境变量；生产可用环境变量覆盖）");
    }

    /** 依次尝试候选路径，返回第一个存在的可读文件 */
    private Path locate() {
        return firstReadable(CANDIDATES);
    }

    /** 工作区明文密钥文件：先试精确相对路径，再逐级向上搜索 */
    private Path locateLoose() {
        Path direct = firstReadable(WORKSPACE_KEY_FILES);
        if (direct != null) {
            return direct;
        }
        // 逐级向上：<cwd>/../glm-keys.txt、<cwd>/../../glm-keys.txt …
        Path dir = Paths.get("").toAbsolutePath().normalize();
        for (int i = 0; i < MAX_ASCENT && dir != null; i++) {
            Path candidate = dir.resolve("glm-keys.txt");
            if (Files.isReadable(candidate) && Files.isRegularFile(candidate)) {
                return candidate;
            }
            dir = dir.getParent();
        }
        return null;
    }

    private Path firstReadable(String[] candidates) {
        for (String candidate : candidates) {
            Path p = Paths.get(candidate).toAbsolutePath().normalize();
            if (Files.isReadable(p) && Files.isRegularFile(p)) {
                return p;
            }
        }
        return null;
    }

    /**
     * 解析"松散"密钥文件：兼容两种写法
     * <pre>
     *   # 注释
     *   YOUR_PROVIDER_KEY       ← 裸值（只有一行 Key）
     *   glm_key=YOUR_PROVIDER_KEY  ← 键值对
     * </pre>
     * 裸值文件（单行）会映射到 {@link #DEFAULT_LOOSE_KEY}。
     *
     * ⚠️ 为什么只对"恰好一行非注释内容"的文件启用裸值模式：
     *    否则一个多行的说明性文本会被误当成 Key，导致带着垃圾去请求上游、
     *    表现为"厂商一直失败然后静默降级"，非常难排查。
     */
    private Map<String, String> parseLooseKeyFile(Path file) {
        Map<String, String> out = new LinkedHashMap<>();
        List<String> meaningful = new ArrayList<>();
        try {
            for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String line = raw.strip();
                if (!line.isEmpty() && !line.startsWith("#")) {
                    meaningful.add(line);
                }
            }
        } catch (IOException e) {
            System.out.println("[secrets] 读取 " + file + " 失败（忽略）: " + e.getMessage());
            return out;
        }

        for (String line : meaningful) {
            int eq = line.indexOf('=');
            if (eq > 0) {
                String k = line.substring(0, eq).trim().toUpperCase().replace('-', '_');
                String v = line.substring(eq + 1).trim();
                if (!v.isEmpty()) {
                    out.put(k, v);
                }
            }
        }
        // 没有键值对、且只有一个有效行 → 视为"裸 Key"
        if (out.isEmpty() && meaningful.size() == 1) {
            out.put(DEFAULT_LOOSE_KEY, meaningful.get(0));
        }
        return out;
    }

    /**
     * 极简 TOML 子集解析：支持
     * <pre>
     *   [section]            # 小节
     *   key = "value"        # 双引号字符串（支持 \" 与 \\ 转义）
     *   key = 'value'        # 单引号字符串（原样，不转义）
     *   key = 123            # 数字/裸值
     *   # 整行注释
     * </pre>
     * 结果是**扁平化**的：{@code [ai] deepseek_key = "x"} → {@code AI_DEEPSEEK_KEY=x}，
     * 与 {@code AiProperties} 期望的环境变量名一致。
     */
    private Map<String, String> parseTomlSubset(Path file) {
        Map<String, String> out = new LinkedHashMap<>();
        String section = "";
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.out.println("[secrets] 读取失败（忽略，仍以 Mock 启动）: " + e.getMessage());
            return out;
        }

        Pattern kv = Pattern.compile("^\\s*([A-Za-z_][A-Za-z0-9_-]*)\\s*=\\s*(.*?)\\s*$");
        for (String raw : lines) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("[")) {
                int end = line.indexOf(']');
                section = end > 0 ? line.substring(1, end).strip() : "";
                continue;
            }
            Matcher m = kv.matcher(line);
            if (!m.matches()) {
                continue;
            }
            String key = m.group(1);
            String value = stripValue(m.group(2));
            if (value == null) {
                continue;
            }
            // [ai] deepseek_key -> AI_DEEPSEEK_KEY
            String full = section.isEmpty()
                    ? key
                    : (section + "_" + key).toUpperCase().replace('-', '_');
            out.put(full, value);
        }
        return out;
    }

    /** 去引号/去行尾注释 */
    private String stripValue(String v) {
        if (v == null) {
            return null;
        }
        String s = v.strip();
        if (s.isEmpty()) {
            return null;
        }
        if (s.charAt(0) == '"') {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\\' && i + 1 < s.length()) {
                    char n = s.charAt(++i);
                    sb.append(n == 'n' ? '\n' : n == 't' ? '\t' : n);
                } else if (c == '"') {
                    return sb.toString();
                } else {
                    sb.append(c);
                }
            }
            return sb.toString(); // 未闭合引号：容错返回已读内容
        }
        if (s.charAt(0) == '\'') {
            int end = s.indexOf('\'', 1);
            return end > 0 ? s.substring(1, end) : s.substring(1);
        }
        // 裸值：截掉行尾注释
        int hash = s.indexOf(" #");
        if (hash > 0) {
            s = s.substring(0, hash).strip();
        }
        return s;
    }

    /** 尽早执行：要在数据源等自动配置解析占位符之前完成 */
    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
