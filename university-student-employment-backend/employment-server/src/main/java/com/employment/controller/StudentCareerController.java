/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.PageQuery;
import com.employment.common.result.PageResult;
import com.employment.common.result.Result;
import com.employment.security.LoginUser;
import com.employment.service.StudentCareerService;
import com.employment.service.CareerScheduleService;
import java.time.YearMonth;
import java.util.List;
import com.employment.service.StudentCareerService.CollectionType;
import com.employment.service.StudentCareerService.Entry;
import com.employment.service.StudentCareerService.Preference;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/students/me")
@PreAuthorize("hasRole('STUDENT')")
@RequiredArgsConstructor
public class StudentCareerController {
    private final StudentCareerService career;
    private final CareerScheduleService schedule;

    @GetMapping("/calendar")
    public Result<List<CareerScheduleService.Item>> month(@AuthenticationPrincipal LoginUser user,
                                                          @RequestParam int year, @RequestParam int month) {
        if (year < 1000 || year > 9998 || month < 1 || month > 12) {
            throw new com.employment.common.exception.BusinessException(400, "请选择有效月份");
        }
        return Result.ok(schedule.month(user.getUserId(), YearMonth.of(year, month)));
    }

    @GetMapping("/preference")
    public Result<Preference> preference(@AuthenticationPrincipal LoginUser user) {
        return Result.ok(career.preference(user.getUserId()));
    }

    @PutMapping("/preference")
    public Result<Void> save(@AuthenticationPrincipal LoginUser user, @Valid @RequestBody Preference body) {
        career.save(user.getUserId(), body);
        return Result.ok();
    }

    @GetMapping("/job-marks")
    public Result<PageResult<Entry>> list(@AuthenticationPrincipal LoginUser user,
                                          @RequestParam CollectionType type, @Valid PageQuery page) {
        return Result.ok(career.list(user.getUserId(), type, page));
    }

    @PutMapping("/history/{jobId}")
    public Result<Boolean> visit(@AuthenticationPrincipal LoginUser user, @PathVariable long jobId) {
        return Result.ok(career.visit(user.getUserId(), jobId));
    }

    @PutMapping("/favorites/{jobId}")
    public Result<Void> favorite(@AuthenticationPrincipal LoginUser user, @PathVariable long jobId) {
        career.favorite(user.getUserId(), jobId);
        return Result.ok();
    }

    @DeleteMapping("/favorites/{jobId}")
    public Result<Void> unsave(@AuthenticationPrincipal LoginUser user, @PathVariable long jobId) {
        career.remove(user.getUserId(), jobId, CollectionType.FAVORITES);
        return Result.ok();
    }

    @DeleteMapping("/history/{jobId}")
    public Result<Void> forget(@AuthenticationPrincipal LoginUser user, @PathVariable long jobId) {
        career.remove(user.getUserId(), jobId, CollectionType.HISTORY);
        return Result.ok();
    }

    @DeleteMapping("/history")
    public Result<Void> clear(@AuthenticationPrincipal LoginUser user) {
        career.clearHistory(user.getUserId());
        return Result.ok();
    }
}
