/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.controller;

import com.employment.common.result.Result;
import com.employment.security.LoginUser;
import com.employment.service.FileService;
import com.employment.service.HiringChatService;
import com.employment.service.HiringChatService.*;
import com.employment.service.ResumeHistoryService;
import com.employment.vo.ResumeVersionVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/chat")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('STUDENT','COMPANY')")
public class HiringChatController {
    private final HiringChatService chat;
    private final ResumeHistoryService history;
    private final FileService files;

    public record Start(Long jobId, Long applicationId) {}

    @PostMapping("/threads")
    public Result<Long> start(@AuthenticationPrincipal LoginUser user, @RequestBody Start input) {
        return Result.ok(chat.start(user,input.jobId(),input.applicationId()));
    }

    @GetMapping("/threads")
    public Result<List<Conversation>> conversations(@AuthenticationPrincipal LoginUser user,
                                                   @RequestParam(required=false) Long selected) {
        return Result.ok(chat.conversations(user.getUserId(),selected));
    }

    @GetMapping("/unread")
    public Result<Long> unread(@AuthenticationPrincipal LoginUser user) {
        return Result.ok(chat.unread(user.getUserId()));
    }

    @GetMapping("/threads/{id}/messages")
    public Result<List<Message>> messages(@AuthenticationPrincipal LoginUser user, @PathVariable long id,
                                          @RequestParam(required=false) Long before) {
        return Result.ok(chat.messages(user.getUserId(),id,before));
    }

    @PostMapping("/threads/{id}/messages")
    public Result<Void> send(@AuthenticationPrincipal LoginUser user, @PathVariable long id,
                             @Valid @RequestBody Draft draft) {
        chat.send(user,id,draft);
        return Result.ok();
    }

    @PutMapping("/threads/{id}/read")
    public Result<Void> read(@AuthenticationPrincipal LoginUser user, @PathVariable long id,
                              @RequestParam long through) {
        chat.read(user.getUserId(),id,through);
        return Result.ok();
    }

    @GetMapping("/messages/{id}/resume")
    public Result<ResumeVersionVO> resume(@AuthenticationPrincipal LoginUser user, @PathVariable long id) {
        return Result.ok(chat.sharedResume(user.getUserId(),id));
    }

    @GetMapping("/messages/{id}/attachments/{attachment}/download")
    public ResponseEntity<Resource> download(@AuthenticationPrincipal LoginUser user, @PathVariable long id,
                                              @PathVariable long attachment) {
        var file = history.requireFile(chat.sharedVersion(user.getUserId(),id),attachment);
        return files.readStored(file.getFilePath(),file.getFileName());
    }
}
