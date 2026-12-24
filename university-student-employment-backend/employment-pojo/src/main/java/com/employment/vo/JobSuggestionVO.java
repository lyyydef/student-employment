/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;

public record JobSuggestionVO(String type, String label, String value, Long jobId) {
    public static JobSuggestionVO fromTag(JobTagVO tag) {
        return new JobSuggestionVO(tag.type(), tag.label(), tag.value(), null);
    }
}
