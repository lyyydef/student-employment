/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.migration;

import org.flywaydb.core.Flyway;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class DatabaseMigration {

    private static final String BASELINE_RESOURCE = "db/migration/V1__released_schema.sql";
    private static final Pattern TABLE = Pattern.compile("(?ms)^CREATE TABLE IF NOT EXISTS ([a-z_]+) \\((.*?)^\\) ENGINE");
    private static final Pattern COLUMN = Pattern.compile("(?m)^    ([a-z_]+)\\s+[A-Z]+");
    private static final Map<String, String> REQUIRED_UNIQUE_INDEXES = Map.of(
            "resume.uk_resume_default_student", "default_student_id",
            "application.uk_app_active_student_job", "student_id,active_job_id",
            "interview_record.uk_interview_application_round", "application_id,round",
            "interview_reschedule_request.uk_reschedule_pending", "pending_interview_id",
            "recruiting_event_registration.PRIMARY", "event_id,student_id");

    private DatabaseMigration() { }

    public static void main(String[] args) throws IOException, SQLException {
        if (args.length != 1 || !Set.of("migrate", "validate", "baseline-v1").contains(args[0])) {
            throw new IllegalArgumentException("Usage: migrate | validate | baseline-v1");
        }
        var dataSource = new DriverManagerDataSource(
                requireEnvironment("MIGRATION_DB_URL"),
                requireEnvironment("MIGRATION_DB_USER"),
                requireEnvironment("MIGRATION_DB_PASSWORD"));
        switch (args[0]) {
            case "migrate" -> configure(dataSource).migrate();
            case "validate" -> configure(dataSource).validate();
            case "baseline-v1" -> baselineV1(dataSource);
            default -> throw new IllegalStateException("Unsupported command");
        }
    }

    static Flyway configure(DataSource dataSource) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .baselineVersion("1")
                .cleanDisabled(true)
                .load();
    }

    static void baselineV1(DataSource dataSource) throws IOException, SQLException {
        requireReleasedSchema(dataSource);
        configure(dataSource).baseline();
    }

    private static void requireReleasedSchema(DataSource dataSource) throws IOException, SQLException {
        String ddl = new ClassPathResource(BASELINE_RESOURCE).getContentAsString(StandardCharsets.UTF_8);
        try (var connection = dataSource.getConnection(); var statement = connection.createStatement()) {
            var columns = new HashMap<String, Set<String>>();
            try (ResultSet rows = statement.executeQuery("""
                    SELECT TABLE_NAME, COLUMN_NAME FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE()
                    """)) {
                while (rows.next()) {
                    columns.computeIfAbsent(rows.getString(1), key -> new HashSet<>()).add(rows.getString(2));
                }
            }
            var tables = TABLE.matcher(ddl);
            while (tables.find()) {
                String table = tables.group(1);
                Set<String> present = columns.getOrDefault(table, Set.of());
                var required = COLUMN.matcher(tables.group(2));
                while (required.find()) {
                    if (!present.contains(required.group(1))) {
                        throw new IllegalStateException("Baseline V1 is missing " + table + "." + required.group(1));
                    }
                }
            }

            var indexes = new HashMap<String, String>();
            try (ResultSet rows = statement.executeQuery("""
                    SELECT CONCAT(TABLE_NAME, '.', INDEX_NAME),
                           GROUP_CONCAT(COLUMN_NAME ORDER BY SEQ_IN_INDEX)
                    FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA = DATABASE() AND NON_UNIQUE = 0
                    GROUP BY TABLE_NAME, INDEX_NAME
                    """)) {
                while (rows.next()) {
                    indexes.put(rows.getString(1), rows.getString(2));
                }
            }
            REQUIRED_UNIQUE_INDEXES.forEach((name, required) -> {
                if (!required.equals(indexes.get(name))) {
                    throw new IllegalStateException("Baseline V1 is missing or has a different unique index: " + name);
                }
            });
        }
    }

    private static String requireEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Set " + name);
        return value;
    }
}
