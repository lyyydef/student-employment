/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.Result;
import com.employment.sms.DemoSmsInbox;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequiredArgsConstructor
@Profile("demo & !prod")
@ConditionalOnProperty(name = "employment.sms.provider", havingValue = "inbox")
@RequestMapping("/api/v1/demo-sms")
public class DemoSmsController {

    private static final String KEY = "[A-Za-z0-9_-]{43}";
    private static final String KEY_HEADER = "X-Demo-Inbox-Key";
    private final DemoSmsInbox inbox;

    @PostMapping("/session")
    public Result<DemoSmsInbox.Invitation> create(@Valid @RequestBody OpenRequest request) {
        return Result.ok(inbox.create(request.operatorKey()));
    }

    @GetMapping("/session")
    public Result<DemoSmsInbox.PairState> state(@RequestHeader(KEY_HEADER) @Pattern(regexp = KEY) String key) {
        return Result.ok(inbox.state(key));
    }

    @PostMapping("/pair")
    public Result<DemoSmsInbox.Receiver> pair(@RequestHeader(KEY_HEADER) @Pattern(regexp = KEY) String key) {
        return Result.ok(inbox.pair(key));
    }

    @GetMapping("/messages")
    public Result<DemoSmsInbox.Mailbox> messages(@RequestHeader(KEY_HEADER) @Pattern(regexp = KEY) String key) {
        return Result.ok(inbox.read(key));
    }

    public record OpenRequest(@NotBlank @Size(max = 128) String operatorKey) { }
}
