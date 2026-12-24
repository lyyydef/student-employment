/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.entity.ApplicationStatusLog;
import com.employment.mapper.ApplicationStatusLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 投递状态流转日志（审计：谁在什么时候把状态从什么改成什么）
 */
@Service
@RequiredArgsConstructor
public class ApplicationStatusLogService {

    private final ApplicationStatusLogMapper statusLogMapper;

    public void log(Long applicationId, String fromStatus, String toStatus,
                    Long operatorId, String operatorRole, String reason) {
        ApplicationStatusLog statusLog = new ApplicationStatusLog();
        statusLog.setApplicationId(applicationId);
        statusLog.setFromStatus(fromStatus);
        statusLog.setToStatus(toStatus);
        statusLog.setOperatorId(operatorId);
        statusLog.setOperatorRole(operatorRole);
        statusLog.setReason(reason);
        statusLogMapper.insert(statusLog);
    }
}
