/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("application_snapshot")
public class ApplicationSnapshot {
    @TableId(type = IdType.INPUT)
    private Long applicationId;
    private Long studentId;
    private Long companyId;
    private Long resumeVersionId;
    private String studentJson;
    private String jobJson;
    private String companyName;
    private LocalDateTime capturedAt;
}
