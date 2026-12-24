/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.state;

import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.RejectReason;
import com.employment.common.exception.BusinessException;
import com.employment.common.constant.ResultCode;
import com.employment.entity.Application;

/**
 * 已投递状态：可撤回、可被企业查看、可超时失效
 */
public enum SubmittedState implements ApplicationState {

    INSTANCE;

    @Override
    public ApplicationStatus getStatus() {
        return ApplicationStatus.SUBMITTED;
    }

    @Override
    public void withdraw(Application application) {
        application.setStatus(ApplicationStatus.WITHDRAWN.name());
        application.setRejectReason(RejectReason.STUDENT_WITHDRAWN.name());
    }

    @Override
    public void view(Application application) {
        application.setStatus(ApplicationStatus.VIEWED.name());
    }

    @Override
    public void expire(Application application) {
        application.setStatus(ApplicationStatus.EXPIRED.name());
        application.setRejectReason(RejectReason.NOT_VIEWED_TIMEOUT.name());
    }

    @Override
    public void confirmOffer(Application application, boolean accept) {
        throw new BusinessException(ResultCode.ILLEGAL_STATE, "当前不在待确认Offer状态");
    }
}