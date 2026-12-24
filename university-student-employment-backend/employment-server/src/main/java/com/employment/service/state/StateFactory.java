/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.state;

import com.employment.common.enums.ApplicationStatus;
import com.employment.entity.Application;
import org.springframework.lang.Nullable;

import java.util.Map;

/**
 * 状态工厂：根据 Application 当前状态返回对应的 ApplicationState 实现
 */
public final class StateFactory {

    private static final Map<String, ApplicationState> ACTIVE_STATES = Map.of(
            ApplicationStatus.SUBMITTED.name(), SubmittedState.INSTANCE,
            ApplicationStatus.VIEWED.name(), ViewedState.INSTANCE,
            ApplicationStatus.INTERVIEWING.name(), InterviewingState.INSTANCE,
            ApplicationStatus.OFFER_PENDING.name(), OfferPendingState.INSTANCE
    );

    private StateFactory() {
    }

    /**
     * 根据投递记录当前状态获取对应的状态对象
     */
    public static ApplicationState of(@Nullable Application application) {
        if (application == null || application.getStatus() == null) {
            throw new IllegalArgumentException("application or status is null");
        }
        String status = application.getStatus();
        ApplicationState state = ACTIVE_STATES.get(status);
        if (state != null) {
            return state;
        }
        try {
            return new TerminalState(ApplicationStatus.valueOf(status));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("未知的投递状态: " + status);
        }
    }
}