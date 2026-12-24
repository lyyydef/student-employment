/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.state;

import com.employment.common.enums.ApplicationStatus;
import com.employment.entity.Application;

/**
 * 投递状态接口（P1 状态模式重构）
 * 替代 ApplicationService 中的 if/else 状态分支
 * 每个状态实现类负责：
 * 1. 校验当前状态是否允许该操作
 * 2. 执行状态数据变更
 * 3. 操作不允许时抛出 BusinessException(ILLEGAL_STATE)
 */
public interface ApplicationState {

    ApplicationStatus getStatus();

    void withdraw(Application application);

    void view(Application application);

    void expire(Application application);

    void confirmOffer(Application application, boolean accept);
}