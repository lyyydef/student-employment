/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.state;

import com.employment.common.enums.ApplicationStatus;
import com.employment.common.exception.BusinessException;
import com.employment.common.constant.ResultCode;
import com.employment.entity.Application;

/**
 * 终态（HIRED/REJECTED/WITHDRAWN/EXPIRED）：
 * 不允许任何流转
 */
public class TerminalState implements ApplicationState {

    private final ApplicationStatus status;

    public TerminalState(ApplicationStatus status) {
        if (!ApplicationStatus.isTerminal(status.name())) {
            throw new IllegalArgumentException(status.name() + " 不是终态");
        }
        this.status = status;
    }

    @Override
    public ApplicationStatus getStatus() {
        return status;
    }

    @Override
    public void withdraw(Application application) {
        throw new BusinessException(ResultCode.ILLEGAL_STATE, "终态不可撤回");
    }

    @Override
    public void view(Application application) {
        throw new BusinessException(ResultCode.ILLEGAL_STATE, "终态不可再查看");
    }

    @Override
    public void expire(Application application) {
        throw new BusinessException(ResultCode.ILLEGAL_STATE, "终态不可再次失效");
    }

    @Override
    public void confirmOffer(Application application, boolean accept) {
        throw new BusinessException(ResultCode.ILLEGAL_STATE, "终态不可确认Offer");
    }
}