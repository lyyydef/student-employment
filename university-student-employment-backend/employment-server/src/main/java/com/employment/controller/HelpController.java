/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.Result;
import com.employment.help.HelpCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class HelpController {
    private final HelpCatalog catalog;

    @GetMapping("/api/v1/help")
    public Result<List<HelpCatalog.Section>> sections() {
        return Result.ok(catalog.sections());
    }
}
