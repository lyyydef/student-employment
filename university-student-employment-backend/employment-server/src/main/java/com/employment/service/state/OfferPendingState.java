/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.state;

import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.RejectReason;
import com.employment.common.exception.BusinessException;
import com.employment.common.constant.ResultCode;
import com.employment.entity.Application;

/**
 * 待确认Offer状态：学生可接受/拒绝、可超时失效
 */
public enum OfferPendingState implements ApplicationState {

    INSTANCE;

    @Override
    public ApplicationStatus getStatus() {
        return ApplicationStatus.OFFER_PENDING;
    }

    @Override
    public void withdraw(Application application) {
        throw new BusinessException(ResultCode.ILLEGAL_STATE, "已在Offer阶段，不可撤回");
    }

    @Override
    public void view(Application application) {
        throw new BusinessException(ResultCode.ILLEGAL_STATE, "当前处于Offer阶段，状态不可回退");
    }

    @Override
    public void expire(Application application) {
        application.setStatus(ApplicationStatus.REJECTED.name());
        application.setRejectReason(RejectReason.OFFER_CONFIRM_TIMEOUT.name());
    }

    @Override
    public void confirmOffer(Application application, boolean accept) {
        if (accept) {
            application.setStatus(ApplicationStatus.HIRED.name());
            application.setRejectReason(null);
        } else {
            application.setStatus(ApplicationStatus.REJECTED.name());
            application.setRejectReason(RejectReason.STUDENT_REJECTED.name());
        }
    }
}