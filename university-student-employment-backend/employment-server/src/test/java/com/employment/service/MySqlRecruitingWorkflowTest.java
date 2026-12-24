/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "mysqlTests", matches = "true")
class MySqlRecruitingWorkflowTest extends RecruitingWorkflowSupport {
    @Override boolean mysql() { return true; }

    @Test void rescheduleMigrationIsRepeatableAndPreservesApplications() {
        applications.apply(1L, 1L, create());
        jdbc.execute("DROP TABLE interview_reschedule_request");
        var migration = new ResourceDatabasePopulator(new FileSystemResource("scripts/stage4-interview-reschedule.sql"));
        migration.execute(jdbc.getDataSource());
        migration.execute(jdbc.getDataSource());

        assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM interview_reschedule_request")).isZero();
    }
}
