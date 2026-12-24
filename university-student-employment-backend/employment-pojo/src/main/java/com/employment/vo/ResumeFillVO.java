/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** AI 从 PDF 里整理出的可填字段。空字段表示原文没写，前端不要拿它覆盖已填内容。 */
@Data
public class ResumeFillVO {

    private String title = "";
    private String intention = "";
    private String phone = "";
    private String email = "";
    private String city = "";
    private String github = "";
    private String summary = "";
    private List<Education> education = new ArrayList<>();
    private List<Project> projects = new ArrayList<>();
    private List<Experience> internships = new ArrayList<>();
    private List<String> skills = new ArrayList<>();
    private List<String> campus = new ArrayList<>();
    /** 实际给出结果的模型，方便确认是不是 SenseNova。 */
    private String provider = "";

    @Data
    public static class Education {
        private String school = "";
        private String major = "";
        private String degree = "";
        private String startDate = "";
        private String endDate = "";
    }

    @Data
    public static class Project {
        private String name = "";
        private String role = "";
        private String desc = "";
        private String startDate = "";
        private String endDate = "";
    }

    @Data
    public static class Experience {
        private String company = "";
        private String role = "";
        private String desc = "";
        private String startDate = "";
        private String endDate = "";
    }
}
