/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "mysqlTests", matches = "true")
class MySqlNotificationOutboxTest extends NotificationOutboxSupport {
    @Override boolean mysql() { return true; }

    @Test void oldInboxRemainsReadableAfterRepeatableMigration() {
        jdbc.update("INSERT INTO notification (user_id,content,is_read) VALUES (3,'old notification',1)");
        jdbc.execute("DROP TABLE notification_outbox");
        var migration = new ResourceDatabasePopulator(
                new FileSystemResource("scripts/stage3-notification-outbox.sql"));
        migration.execute(jdbc.getDataSource());
        migration.execute(jdbc.getDataSource());

        assertThat(count("SELECT COUNT(*) FROM notification WHERE is_read=1")).isEqualTo(1);
        applications.apply(1L, 1L, create());
        outbox.deliver(outbox.dueEvents().getFirst());
        assertThat(count("SELECT COUNT(*) FROM notification")).isEqualTo(2);
    }
}
