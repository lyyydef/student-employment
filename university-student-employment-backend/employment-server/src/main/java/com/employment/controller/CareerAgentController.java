/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.Result;
import com.employment.security.LoginUser;
import com.employment.service.CareerAgent;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class CareerAgentController {
    private final CareerAgent agent;

    @PostMapping("/api/v1/students/me/agent")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<CareerAgent.Report> search(@AuthenticationPrincipal LoginUser user,@Valid @RequestBody CareerAgent.Search search) {
        return Result.ok(agent.search(user.getUserId(),search));
    }
}
