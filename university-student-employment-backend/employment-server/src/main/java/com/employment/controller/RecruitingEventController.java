/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.PageResult;
import com.employment.common.result.Result;
import com.employment.security.LoginUser;
import com.employment.service.RecruitingEventService;
import com.employment.service.RecruitingEventService.Attendee;
import com.employment.service.RecruitingEventService.CalendarEvent;
import com.employment.service.RecruitingEventService.Decision;
import com.employment.service.RecruitingEventService.Draft;
import com.employment.service.RecruitingEventService.Event;
import com.employment.service.RecruitingEventService.Participation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class RecruitingEventController {
    private final RecruitingEventService events;

    @GetMapping("/recruiting-events")
    public Result<PageResult<Event>> upcoming(@RequestParam(defaultValue = "1") int pageNum,
                                              @RequestParam(defaultValue = "12") int pageSize) {
        return Result.ok(events.upcoming(Math.max(pageNum, 1), Math.clamp(pageSize, 1, 30)));
    }

    @GetMapping("/recruiting-events/{id}")
    public Result<Event> detail(@PathVariable long id) {
        return Result.ok(events.publicDetail(id));
    }

    @GetMapping("/recruiting-events/calendar")
    public Result<List<CalendarEvent>> calendar(@RequestParam int year, @RequestParam int month) {
        return Result.ok(events.calendarMonth(year, month));
    }

    @GetMapping("/student/recruiting-events")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<List<Event>> mine(@AuthenticationPrincipal LoginUser user) {
        return Result.ok(events.myEvents(user.getUserId()));
    }

    @GetMapping("/student/recruiting-events/{id}/registration")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<Boolean> registration(@AuthenticationPrincipal LoginUser user, @PathVariable long id) {
        return Result.ok(events.isRegistered(user.getUserId(), id));
    }

    @PutMapping("/student/recruiting-events/{id}/registration")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<Void> register(@AuthenticationPrincipal LoginUser user, @PathVariable long id) {
        events.register(user.getUserId(), id);
        return Result.ok();
    }

    @GetMapping("/student/recruiting-events/{id}/participation")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<Participation> participation(@AuthenticationPrincipal LoginUser user, @PathVariable long id) {
        return Result.ok(events.participation(user.getUserId(), id));
    }

    @PutMapping("/student/recruiting-events/{id}/check-in")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<Participation> checkIn(@AuthenticationPrincipal LoginUser user, @PathVariable long id) {
        return Result.ok(events.checkIn(user.getUserId(), id));
    }

    @DeleteMapping("/student/recruiting-events/{id}/registration")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<Void> cancel(@AuthenticationPrincipal LoginUser user, @PathVariable long id) {
        events.cancel(user.getUserId(), id);
        return Result.ok();
    }

    @GetMapping("/company/recruiting-events")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<List<Event>> companyEvents(@AuthenticationPrincipal LoginUser user) {
        return Result.ok(events.companyEvents(user.getUserId()));
    }

    @PostMapping("/company/recruiting-events")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<Void> submit(@AuthenticationPrincipal LoginUser user, @Valid @RequestBody Draft draft) {
        events.submit(user.getUserId(), null, draft);
        return Result.ok();
    }

    @PutMapping("/company/recruiting-events/{id}")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<Void> resubmit(@AuthenticationPrincipal LoginUser user, @PathVariable long id,
                                 @Valid @RequestBody Draft draft) {
        events.submit(user.getUserId(), id, draft);
        return Result.ok();
    }

    @GetMapping("/company/recruiting-events/{id}/attendees")
    @PreAuthorize("hasRole('COMPANY')")
    public Result<List<Attendee>> roster(@AuthenticationPrincipal LoginUser user, @PathVariable long id) {
        return Result.ok(events.roster(user.getUserId(), id));
    }

    @GetMapping("/admin/recruiting-events")
    public Result<List<Event>> reviewQueue() {
        return Result.ok(events.reviewQueue());
    }

    @PutMapping("/admin/recruiting-events/{id}/review")
    public Result<Void> review(@PathVariable long id, @Valid @RequestBody Decision decision) {
        events.review(id, decision);
        return Result.ok();
    }
}
