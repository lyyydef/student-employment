/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("resume_version")
public class ResumeVersion {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long resumeId;
    private Long studentId;
    private Integer versionNo;
    private String reason;
    private String resumeJson;
    private String attachmentsJson;
    private LocalDateTime capturedAt;
}
