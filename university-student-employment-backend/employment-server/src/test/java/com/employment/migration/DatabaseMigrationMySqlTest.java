/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.migration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfSystemProperty(named = "mysqlTests", matches = "true")
class DatabaseMigrationMySqlTest {

    private JdbcTemplate administrator;
    private DriverManagerDataSource target;
    private String database;

    @BeforeEach
    void createDatabase() {
        String server = System.getenv().getOrDefault("TEST_MYSQL_SERVER", "jdbc:mysql://127.0.0.1:3306/");
        if (!server.matches("jdbc:mysql://[a-zA-Z0-9.:-]+/")) throw new IllegalArgumentException("Invalid test server");
        String user = System.getenv().getOrDefault("TEST_MYSQL_USER", "root");
        String password = java.util.Objects.requireNonNull(System.getenv("TEST_MYSQL_PASSWORD"),
                "TEST_MYSQL_PASSWORD is required");
        database = "campus_migration_test_" + UUID.randomUUID().toString().replace("-", "");
        administrator = new JdbcTemplate(new DriverManagerDataSource(server, user, password));
        administrator.execute("CREATE DATABASE " + database + " CHARACTER SET utf8mb4");
        target = new DriverManagerDataSource(server + database + "?serverTimezone=Asia/Shanghai", user, password);
    }

    @AfterEach
    void dropDatabase() {
        if (administrator != null && database.matches("campus_migration_test_[a-f0-9]{32}")) {
            administrator.execute("DROP DATABASE " + database);
        }
    }

    @Test
    void createsEmptySchemaAndValidatesRepeatableDeployment() {
        var migration = DatabaseMigration.configure(target);
        assertThat(migration.migrate().migrationsExecuted).isEqualTo(7);
        assertThat(migration.migrate().migrationsExecuted).isZero();
        migration.validate();
        var db = new JdbcTemplate(target);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM sys_user", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM recruiting_event_participation", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM account_reset_request", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM student_job_mark", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT COUNT(*) FROM student_job_preference", Integer.class)).isZero();
    }

    @Test
    void baselinesReleasedDatabaseWithoutReplacingRows() throws Exception {
        createReleasedSchema();
        var db = new JdbcTemplate(target);
        db.update("INSERT INTO company (id,user_id,company_name) VALUES (1,12,'Fixture')");
        db.update("INSERT INTO student (id,user_id) VALUES (2,15)");
        db.update("""
                INSERT INTO recruiting_event (id,company_id,title,event_type,starts_at,location,description)
                VALUES (3,1,'Fixture','TALK',CURRENT_TIMESTAMP,'Fixture','Fixture')
                """);
        db.update("INSERT INTO recruiting_event_registration VALUES (3,2,CURRENT_TIMESTAMP)");
        db.update("INSERT INTO sys_user (id,username,password,role_key) VALUES (15,'fixture','fixture','STUDENT')");
        db.update("INSERT INTO account_phone (user_id,phone) VALUES (15,'19900000015')");

        assertThatThrownBy(() -> DatabaseMigration.configure(target).migrate())
                .isInstanceOf(org.flywaydb.core.api.FlywayException.class);
        DatabaseMigration.baselineV1(target);
        var migration = DatabaseMigration.configure(target);
        assertThat(migration.migrate().migrationsExecuted).isEqualTo(6);
        assertThat(migration.migrate().migrationsExecuted).isZero();
        migration.validate();
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM recruiting_event_registration WHERE event_id=3 AND student_id=2
                """, Integer.class)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM recruiting_event_participation", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT credential_version FROM sys_user WHERE id=15", Integer.class)).isZero();
        assertThat(db.queryForObject("SELECT phone FROM account_phone WHERE user_id=15", String.class))
                .isEqualTo("19900000015");
        db.update("INSERT INTO sys_user (id,username,password,role_key) VALUES (16,'new-fixture','fixture','STUDENT')");
        db.update("INSERT INTO account_password_phone (user_id,phone) VALUES (16,'19900000016')");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM account_phone WHERE user_id=16", Integer.class)).isZero();
    }

    @Test
    void refusesSchemaWithMissingConstraint() {
        createReleasedSchema();
        var db = new JdbcTemplate(target);
        db.execute("ALTER TABLE resume DROP INDEX uk_resume_default_student");
        assertThatThrownBy(() -> DatabaseMigration.baselineV1(target))
                .hasMessageContaining("resume.uk_resume_default_student");
        assertThat(db.queryForObject("""
                SELECT COUNT(*) FROM information_schema.TABLES
                WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='flyway_schema_history'
                """, Integer.class)).isZero();
    }

    private void createReleasedSchema() {
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V1__released_schema.sql")).execute(target);
    }
}
