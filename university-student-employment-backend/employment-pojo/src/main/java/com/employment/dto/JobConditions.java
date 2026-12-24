/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.dto;

import com.employment.entity.Job;
import jakarta.validation.constraints.*;
import java.time.LocalDate;

public record JobConditions(
        @Size(max = 40) String city,
        @Size(max = 200) String address,
        @Pattern(regexp = "实习|全职|兼职") String jobType,
        @Size(max = 20) String education,
        @Min(2000) @Max(2100) Integer graduationYear,
        @Min(1) @Max(100000) Integer headcount,
        @Min(1) @Max(7) Integer daysPerWeek,
        @Min(1) @Max(36) Integer internMonths,
        @FutureOrPresent(message = "招聘截止日期不能早于今天") LocalDate deadline,
        @Size(max = 200) String benefits) {

    public static JobConditions from(Job job) {
        return new JobConditions(job.getCity(), job.getAddress(), job.getJobType(), job.getEducation(),
                job.getGraduationYear(), job.getHeadcount(), job.getDaysPerWeek(), job.getInternMonths(),
                job.getDeadline(), job.getBenefits());
    }

    public void applyTo(Job job) {
        job.setCity(city == null ? null : city.strip());
        job.setAddress(address == null ? null : address.strip());
        job.setJobType(jobType == null ? null : jobType.strip());
        job.setEducation(education == null ? null : education.strip());
        job.setGraduationYear(graduationYear);
        job.setHeadcount(headcount);
        job.setDaysPerWeek(daysPerWeek);
        job.setInternMonths(internMonths);
        job.setDeadline(deadline);
        job.setBenefits(benefits == null ? null : benefits.strip());
    }
}
