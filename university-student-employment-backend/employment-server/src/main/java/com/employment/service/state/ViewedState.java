/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.state;

import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.RejectReason;
import com.employment.common.exception.BusinessException;
import com.employment.common.constant.ResultCode;
import com.employment.entity.Application;

/**
 * 已查看状态：学生可撤回、可发起面试（外部触发）、可超时失效
 */
public enum ViewedState implements ApplicationState {

    INSTANCE;

    @Override
    public ApplicationStatus getStatus() {
        return ApplicationStatus.VIEWED;
    }

    @Override
    public void withdraw(Application application) {
        application.setStatus(ApplicationStatus.WITHDRAWN.name());
        application.setRejectReason(RejectReason.STUDENT_WITHDRAWN.name());
    }

    @Override
    public void view(Application application) {
        throw new BusinessException(ResultCode.ILLEGAL_STATE, "企业已查看过该投递");
    }

    @Override
    public void expire(Application application) {
        application.setStatus(ApplicationStatus.EXPIRED.name());
        application.setRejectReason(RejectReason.VIEWED_NO_INVITE_TIMEOUT.name());
    }

    @Override
    public void confirmOffer(Application application, boolean accept) {
        throw new BusinessException(ResultCode.ILLEGAL_STATE, "当前不在待确认Offer状态");
    }
}