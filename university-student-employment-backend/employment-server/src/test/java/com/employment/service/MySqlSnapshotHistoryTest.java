/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
@EnabledIfSystemProperty(named="mysqlTests", matches="true")
class MySqlSnapshotHistoryTest extends SnapshotHistorySupport {
    @Override boolean mysql() { return true; }
    @org.junit.jupiter.api.Test void migrationIsRepeatableAndDoesNotFabricateHistory() {
        long id=create();
        jdbc.update("INSERT INTO application(student_id,job_id,resume_id) VALUES (1,1,?)",id);
        jdbc.execute("DROP TABLE application_snapshot"); jdbc.execute("DROP TABLE resume_version");
        var script=new org.springframework.jdbc.datasource.init.ResourceDatabasePopulator(
                new org.springframework.core.io.FileSystemResource("scripts/stage2-history.sql"));
        script.execute(jdbc.getDataSource()); script.execute(jdbc.getDataSource());
        org.assertj.core.api.Assertions.assertThat(count("SELECT COUNT(*) FROM application")).isEqualTo(1);
        org.assertj.core.api.Assertions.assertThat(count("SELECT COUNT(*) FROM application_snapshot")).isZero();
        org.assertj.core.api.Assertions.assertThat(count("SELECT COUNT(*) FROM resume_version")).isZero();
    }
}
