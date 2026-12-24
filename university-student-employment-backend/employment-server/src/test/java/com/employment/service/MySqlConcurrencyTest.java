/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import static org.assertj.core.api.Assertions.*;
@EnabledIfSystemProperty(named = "mysqlTests", matches = "true")
class MySqlConcurrencyTest extends StageOneConcurrencySupport {
    @Override boolean mysql() { return true; }

    @Test void usesProductionIsolationLevel() {
        assertThat(jdbc.queryForObject("SELECT @@transaction_isolation", String.class)).isEqualTo("REPEATABLE-READ");
    }

    private void legacySchema() {
        jdbc.execute("ALTER TABLE resume DROP INDEX uk_resume_default_student, DROP CHECK ck_resume_default, DROP COLUMN default_student_id");
        jdbc.execute("ALTER TABLE application DROP INDEX uk_app_active_student_job, DROP INDEX idx_app_student_created, DROP COLUMN active_job_id");
        jdbc.execute("ALTER TABLE interview_record DROP INDEX uk_interview_application_round");
    }
    private void upgrade() {
        new ResourceDatabasePopulator(new FileSystemResource("scripts/stage1-constraints.sql")).execute(jdbc.getDataSource());
    }

    @Test void existingSchemaUpgradePreservesDataAndEnforcesConstraints() {
        legacySchema();
        long id = create();
        upgrade();
        assertThat(resumes.getMyResume(1L).getId()).isEqualTo(id);
        databaseRejectsDuplicateActiveApplicationsButAllowsHistory();
        databaseRejectsDuplicateInterviewRound();
        databaseRejectsTwoDefaultsEvenWithoutServiceLocks();
    }

    @Test void duplicateLegacyDefaultsFailUpgradeWithoutDeletingData() {
        legacySchema();
        jdbc.update("INSERT INTO resume (student_id,is_default) VALUES (1,1),(1,1)");
        assertThatThrownBy(this::upgrade).isInstanceOf(org.springframework.jdbc.datasource.init.ScriptException.class);
        assertThat(count("SELECT COUNT(*) FROM resume")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='resume' AND column_name='default_student_id'")).isZero();
    }
}
