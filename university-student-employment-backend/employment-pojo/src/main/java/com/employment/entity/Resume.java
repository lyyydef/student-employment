/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 学生简历表（一人可有多份简历；is_default=1 标记“默认对外使用”的那一份）
 */
@Data
@TableName("resume")
public class Resume {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long studentId;

    /** 简历标题（如 2026秋招-后端） */
    private String title;

    /** 是否默认对外使用：1是 0否 */
    private Integer isDefault;

    /** 教育经历 JSON 数组文本 */
    private String educationJson;

    /** 项目经历 JSON 数组文本 */
    private String projectJson;

    /** 技能 JSON 数组文本 */
    private String skillJson;

    /** 个人简介 */
    private String summary;

    /** 求职意向，如 Java 开发工程师 / 后端开发 */
    private String intention;

    private String phone;

    private String email;

    private String city;

    /** GitHub 或个人主页 */
    private String github;

    /** 实习经历 JSON 数组文本 */
    private String internshipJson;

    /** 校园经历与证书 JSON 数组文本 */
    private String campusJson;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}