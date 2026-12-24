/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 简历附件表（仅 PDF、UUID 重命名、本地磁盘存储）
 */
@Data
@TableName("resume_attachment")
public class ResumeAttachment {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long resumeId;

    /** 原始文件名 */
    private String fileName;

    /** 存储相对路径（/uploads/resume/xxx.pdf） */
    private String filePath;

    /** 文件大小（字节） */
    private Long fileSize;

    private LocalDateTime uploadTime;
}
