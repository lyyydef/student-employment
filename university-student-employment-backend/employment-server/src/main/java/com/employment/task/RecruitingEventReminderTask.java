/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.task;

import com.employment.service.RecruitingEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RecruitingEventReminderTask {
    private final RecruitingEventService events;

    @Scheduled(fixedDelayString = "${employment.recruiting-event.reminder-interval-ms:60000}",
            initialDelayString = "${employment.recruiting-event.reminder-interval-ms:60000}")
    public void notifyRegisteredStudents() {
        events.enqueueReminders();
    }
}
