/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.state;

import com.employment.common.enums.ApplicationStatus;
import com.employment.common.enums.RejectReason;
import com.employment.common.exception.BusinessException;
import com.employment.common.constant.ResultCode;
import com.employment.entity.Application;

/**
 * 面试中状态（复合状态）：
 * 内部嵌套多轮面试（初试/复试/终面），由 InterviewService 管理
 * 本状态不应被直接撤销/查看/确认Offer，仅可被外部超时扫描触发失效
 */
public enum InterviewingState implements ApplicationState {

    INSTANCE;

    @Override
    public ApplicationStatus getStatus() {
        return ApplicationStatus.INTERVIEWING;
    }

    @Override
    public void withdraw(Application application) {
        throw new BusinessException(ResultCode.ILLEGAL_STATE, "面试中不可撤回投递");
    }

    @Override
    public void view(Application application) {
        // 幂等：已经在面试中，再次查看不做状态变更
    }

    @Override
    public void expire(Application application) {
        // 超时由 TimeoutScanTask 根据 interviewRecord 判定后调用
        application.setStatus(ApplicationStatus.REJECTED.name());
        // reason 由外部（TimeoutScanTask）设置，因为需要区分是学生超时还是企业超时
    }

    @Override
    public void confirmOffer(Application application, boolean accept) {
        throw new BusinessException(ResultCode.ILLEGAL_STATE, "当前不在待确认Offer状态");
    }
}