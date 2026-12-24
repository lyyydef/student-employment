/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.Result;
import com.employment.dto.StudentProfileRequest;
import com.employment.security.LoginUser;
import com.employment.service.AuthService;
import com.employment.vo.UserVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 学生资料：只允许改自己的，用户身份从登录态取。
 */
@Tag(name = "学生", description = "学生资料维护")
@RestController
@RequestMapping("/api/v1/students")
@RequiredArgsConstructor
public class StudentController {

    private final AuthService authService;

    @Operation(summary = "修改本人资料", description = "姓名、专业、毕业年份、学历。专业按填写值精确匹配同专业情报")
    @PutMapping("/me")
    @PreAuthorize("hasRole('STUDENT')")
    public Result<UserVO> updateMe(@Parameter(description = "学生资料", required = true)
                                   @Valid @RequestBody StudentProfileRequest request,
                                   @Parameter(hidden = true) @AuthenticationPrincipal LoginUser loginUser) {
        return Result.ok(authService.updateStudentProfile(loginUser.getUserId(), request));
    }
}
