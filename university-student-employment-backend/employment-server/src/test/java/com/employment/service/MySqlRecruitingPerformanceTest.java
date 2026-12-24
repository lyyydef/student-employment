/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.EmploymentApplication;
import com.employment.security.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;

/** 通过 HTTP 压测真实 Spring Boot 与独立 MySQL，默认测试不会运行。 */
@EnabledIfSystemProperty(named = "performanceTests", matches = "true")
class MySqlRecruitingPerformanceTest extends DatabaseServiceFixture {
    private static final int READ_SAMPLES = 600;
    private static final int WRITE_SAMPLES = 480;
    private static final ObjectMapper JSON = new ObjectMapper();

    @Override boolean mysql() { return true; }

    @Test void benchmarkRecruitingEndpoints() throws Exception {
        seed();
        var dataSource = (DriverManagerDataSource) jdbc.getDataSource();
        // 使用高优先级参数绑定到测试库和随机回环端口。
        try (var app = new SpringApplicationBuilder(EmploymentApplication.class).run(
                "--spring.profiles.active=benchmark", "--spring.sql.init.mode=never",
                "--spring.datasource.url=" + dataSource.getUrl(),
                "--spring.datasource.username=" + dataSource.getUsername(),
                "--spring.datasource.password=" + dataSource.getPassword(),
                "--server.address=127.0.0.1", "--server.port=0",
                "--spring.datasource.hikari.maximum-pool-size=16",
                "--employment.rate-limit.max-per-minute=5000",
                "--employment.file.upload-dir=" + uploadDir,
                "--ai.gateway.deepseek.api-key=", "--ai.gateway.mimo.api-key=", "--ai.gateway.glm.api-key=",
                "--logging.file.name=target/stage4-benchmark-server.log",
                "--logging.level.root=WARN", "--spring.main.banner-mode=off");
             var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                     .version(HttpClient.Version.HTTP_1_1).build()) {

            int port = ((ServletWebServerApplicationContext) app).getWebServer().getPort();
            String base = "http://127.0.0.1:" + port + "/api/v1";
            HikariDataSource pool = app.getBean(HikariDataSource.class);
            JwtUtil jwt = app.getBean(JwtUtil.class);
            String company = jwt.generateAccessToken(3L, "perf-company", "COMPANY");
            List<String> students = new ArrayList<>();
            for (long id = 100; id <= 499; id++) {
                students.add(jwt.generateAccessToken(id, "perf-student-" + id, "STUDENT"));
            }

            IntFunction<HttpRequest> jobs = i -> get(base + "/jobs?pageNum=" + (1 + i % 10) + "&pageSize=20&keyword=Java", null);
            IntFunction<HttpRequest> candidates = i -> get(base + "/company/applications?pageNum=" + (1 + i % 10) + "&pageSize=20", company);
            IntFunction<HttpRequest> apply = i -> post(base + "/applications", students.get(i / 8),
                    "{\"jobId\":" + (1 + i % 8) + "}");

            // 每个入口预热。投递用不同学生批次，单人最多八次并投往不同职位。
            for (var metrics : List.of(run(client, pool, "职位列表（预热）", jobs, 96, 8, 0),
                    run(client, pool, "候选人列表（预热）", candidates, 96, 8, 0),
                    run(client, pool, "创建投递（预热）", apply, 64, 8, 0))) {
                assertThat(metrics.errors()).as(metrics.toString()).isZero();
            }

            List<Metrics> results = new ArrayList<>();
            for (int concurrency : List.of(8, 16)) {
                results.add(run(client, pool, "职位列表", jobs, READ_SAMPLES, concurrency, 0));
                results.add(run(client, pool, "候选人列表", candidates, READ_SAMPLES, concurrency, 0));
                int offset = concurrency == 8 ? 64 : 64 + WRITE_SAMPLES;
                results.add(run(client, pool, "创建投递", apply, WRITE_SAMPLES, concurrency, offset));
            }
            writeReport(results);
            assertThat(results).allSatisfy(metrics -> assertThat(metrics.errors()).as(metrics.toString()).isZero());
            assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(10_000 + 64 + 2 * WRITE_SAMPLES);
            verifyWorkflowOverHttp(client, base, company, students.getLast());
        }
    }

    private static void verifyWorkflowOverHttp(HttpClient client, String base, String company, String student) throws Exception {
        long rejected = data(client, post(base + "/applications", student, "{\"jobId\":1}")).path("id").asLong();
        String rejectUrl = base + "/applications/" + rejected + "/reject";
        var denied = client.send(put(rejectUrl, student, "{\"reason\":\"不匹配\"}"), HttpResponse.BodyHandlers.discarding());
        assertThat(denied.statusCode()).isEqualTo(403);
        assertThat(data(client, put(rejectUrl, company, "{\"reason\":\"不匹配\"}")).path("rejectReason").asText())
                .isEqualTo("COMPANY_SCREENING_REJECTED");

        long application = data(client, post(base + "/applications", student, "{\"jobId\":2}")).path("id").asLong();
        data(client, put(base + "/applications/" + application + "/view", company, "{}"));
        var formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        LocalDateTime proposed = LocalDateTime.now().plusDays(2).withNano(0);
        long interview = data(client, post(base + "/interviews/" + application + "/invite", company,
                "{\"interviewTime\":\"" + proposed.minusDays(1).format(formatter) + "\",\"location\":\"线上\"}")).path("id").asLong();
        String history = base + "/interviews/" + interview + "/reschedule-requests";
        long reschedule = data(client, post(history, student,
                "{\"proposedTime\":\"" + proposed.format(formatter) + "\",\"reason\":\"课程冲突\"}")).path("id").asLong();
        data(client, put(base + "/interview-reschedule-requests/" + reschedule + "/decision", company, "{\"approved\":true}"));
        assertThat(data(client, get(history, student)).path("list").get(0).path("status").asText()).isEqualTo("APPROVED");
        var updated = data(client, get(base + "/interviews/records/" + application, company)).get(0);
        assertThat(updated.path("status").asText()).isEqualTo("CONFIRMED");
        assertThat(LocalDateTime.parse(updated.path("interviewTime").asText().replace(' ', 'T'))).isEqualTo(proposed);
    }

    private static com.fasterxml.jackson.databind.JsonNode data(HttpClient client, HttpRequest request) throws Exception {
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("%s %s: %s", request.method(), request.uri().getPath(), response.body()).isEqualTo(200);
        var body = JSON.readTree(response.body());
        assertThat(body.path("code").asInt()).isEqualTo(200);
        return body.path("data");
    }

    private void seed() {
        jdbc.update("INSERT INTO sys_user(id,username,password,role_key) VALUES (3,'perf-company','unused','COMPANY')");
        List<Object[]> people = new ArrayList<>();
        for (int id = 100; id <= 499; id++) people.add(new Object[]{id, id});
        jdbc.batchUpdate("INSERT INTO student(id,user_id,real_name,major,graduation_year,education) VALUES (?,?,'测试学生','计算机',2027,'本科')", people);
        jdbc.update("INSERT INTO sys_user(id,username,password,role_key) SELECT user_id,CONCAT('perf-student-',user_id),'unused','STUDENT' FROM student WHERE id>=100");
        jdbc.update("INSERT INTO resume(id,student_id,title,is_default,education_json,project_json,skill_json,summary) "
                + "SELECT id,id,'Java 简历',1,'[{}]','[{}]','[\"Java\"]','合成简历样本' FROM student WHERE id>=100");

        List<Object[]> jobs = new ArrayList<>();
        for (int job = 21; job <= 5_000; job++) jobs.add(new Object[]{job, job <= 250 ? 1 : 2, "Java 岗位 " + job});
        jdbc.update("INSERT INTO company(id,user_id,company_name,audit_status) VALUES (2,4,'测试企业 B','APPROVED')");
        jdbc.batchUpdate("INSERT INTO job(id, company_id, title, description, requirement, audit_status) VALUES (?,?,?,'校园招聘','Java','APPROVED')", jobs);

        List<Object[]> applications = new ArrayList<>();
        for (int i = 0; i < 10_000; i++) {
            int student = 100 + i / 25;
            int job = i % 5 == 0 ? 21 + i % 225 : 251 + i % 4750;
            applications.add(new Object[]{job, student, student});
        }
        jdbc.batchUpdate("INSERT INTO application(job_id,student_id,resume_id,status,create_time) "
                + "VALUES (?,?,?,'VIEWED',CURRENT_TIMESTAMP - INTERVAL 2 DAY)", applications);
        jdbc.update("INSERT INTO resume_version(id,resume_id,student_id,version_no,reason,resume_json,attachments_json,captured_at) "
                + "SELECT id,id,student_id,1,'APPLICATION',JSON_OBJECT('id',id,'studentId',student_id,'title',title,"
                + "'skillJson',skill_json,'educationJson',education_json,'projectJson',project_json,'summary',summary),'[]',CURRENT_TIMESTAMP FROM resume");
        jdbc.update("INSERT INTO application_snapshot(application_id,student_id,company_id,resume_version_id,student_json,job_json,company_name,captured_at) "
                + "SELECT a.id,a.student_id,j.company_id,a.resume_id,JSON_OBJECT('id',s.id,'realName',s.real_name,'major',s.major),"
                + "JSON_OBJECT('id',j.id,'title',j.title,'companyId',j.company_id),c.company_name,a.create_time "
                + "FROM application a JOIN student s ON s.id=a.student_id JOIN job j ON j.id=a.job_id JOIN company c ON c.id=j.company_id");
        assertThat(count("SELECT COUNT(*) FROM application_snapshot")).isEqualTo(10_000);
    }

    private static HttpRequest get(String url, String token) {
        return request(url, token).GET().build();
    }

    private static HttpRequest post(String url, String token, String body) {
        return request(url, token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private static HttpRequest put(String url, String token, String body) {
        return request(url, token).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    private static HttpRequest.Builder request(String url, String token) {
        var builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return builder;
    }

    private static Metrics run(HttpClient client, HikariDataSource pool, String name, IntFunction<HttpRequest> request,
                               int count, int concurrency, int offset) throws Exception {
        var ready = new CountDownLatch(concurrency);
        var start = new CountDownLatch(1);
        var next = new AtomicInteger();
        var activePeak = new AtomicInteger();
        var waitingPeak = new AtomicInteger();
        var samples = new Sample[count];
        try (var executor = Executors.newFixedThreadPool(concurrency);
             var observer = Executors.newSingleThreadScheduledExecutor()) {
            List<Future<?>> workers = new ArrayList<>();
            for (int worker = 0; worker < concurrency; worker++) {
                workers.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("压测未按时开始");
                    for (int i = next.getAndIncrement(); i < count; i = next.getAndIncrement()) {
                        samples[i] = measure(client, request.apply(offset + i));
                    }
                    return null;
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            var poolSample = observer.scheduleAtFixedRate(() -> {
                HikariPoolMXBean view = pool.getHikariPoolMXBean();
                if (view != null) {
                    activePeak.accumulateAndGet(view.getActiveConnections(), Math::max);
                    waitingPeak.accumulateAndGet(view.getThreadsAwaitingConnection(), Math::max);
                }
            }, 0, 10, TimeUnit.MILLISECONDS);
            long began = System.nanoTime();
            start.countDown();
            try {
                for (Future<?> worker : workers) worker.get(90, TimeUnit.SECONDS);
            } finally {
                poolSample.cancel(false);
            }
            double seconds = (System.nanoTime() - began) / 1e9;
            double[] elapsed = Arrays.stream(samples).mapToDouble(Sample::elapsedMillis).sorted().toArray();
            Map<String, Integer> outcomes = new TreeMap<>();
            for (Sample sample : samples) outcomes.merge(sample.result(), 1, Integer::sum);
            return new Metrics(name, concurrency, count, count / seconds,
                    pct(elapsed, 0.50), pct(elapsed, 0.95), pct(elapsed, 0.99),
                    count - outcomes.getOrDefault("OK", 0), outcomes, activePeak.get(), waitingPeak.get());
        } finally {
            start.countDown();
        }
    }

    private static Sample measure(HttpClient client, HttpRequest request) throws InterruptedException {
        long started = System.nanoTime();
        String result;
        try {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            int code = JSON.readTree(response.body()).path("code").asInt(-1);
            result = response.statusCode() == 200 && code == 200 ? "OK" : "HTTP " + response.statusCode() + " / " + code;
        } catch (IOException failure) {
            result = failure.getClass().getSimpleName();
        }
        return new Sample((System.nanoTime() - started) / 1e6, result);
    }

    private static double pct(double[] samples, double fraction) {
        return samples[(int) Math.ceil(samples.length * fraction) - 1];
    }

    private void writeReport(List<Metrics> results) throws IOException {
        StringBuilder report = new StringBuilder();
        report.append("MySQL ").append(jdbc.queryForObject("SELECT VERSION()", String.class))
                .append(" / ").append(jdbc.queryForObject("SELECT @@transaction_isolation", String.class))
                .append(", Java ").append(System.getProperty("java.version"))
                .append(", ").append(System.getProperty("os.name"))
                .append(", JVM 可用逻辑 CPU ").append(Runtime.getRuntime().availableProcessors()).append("\n\n");
        report.append("| 接口 | 并发 | 请求数 | 请求/秒 | P50 ms | P95 ms | P99 ms | 错误率 | 响应分类 | 活跃连接峰值 | 等待连接峰值 |\n")
                .append("| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- | ---: | ---: |\n");
        for (Metrics row : results) report.append(String.format(Locale.ROOT,
                "| %s | %d | %d | %.1f | %.2f | %.2f | %.2f | %.2f%% | %s | %d | %d |%n",
                row.name(), row.concurrency(), row.count(), row.rps(), row.p50(), row.p95(), row.p99(),
                100.0 * row.errors() / row.count(), row.outcomes(), row.activePeak(), row.waitingPeak()));
        Files.writeString(Path.of("target/stage4-performance.md"), report.toString());
        System.out.println(report);
    }

    private record Sample(double elapsedMillis, String result) {}
    private record Metrics(String name, int concurrency, int count, double rps, double p50, double p95,
                           double p99, int errors, Map<String, Integer> outcomes, int activePeak, int waitingPeak) {}
}
