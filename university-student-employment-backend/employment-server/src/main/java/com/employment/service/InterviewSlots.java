/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.common.exception.BusinessException;
import com.employment.entity.InterviewRecord;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

final class InterviewSlots {
    private InterviewSlots() {}

    static void assign(InterviewRecord record, LocalDateTime first, List<String> alternatives) {
        record.setInterviewTime(first);
        if (alternatives == null || alternatives.isEmpty()) return;
        LocalDateTime now = LocalDateTime.now();
        if (first == null || !first.isAfter(now) || alternatives.size() > 4) {
            throw new BusinessException(400, "面试时间需晚于现在，最多提供 5 个时间");
        }
        List<LocalDateTime> times = new ArrayList<>();
        for (String raw : alternatives) {
            var time = parse(raw);
            if (!time.isAfter(now) || time.equals(first) || times.contains(time)) {
                throw new BusinessException(400, "请选择不重复的未来时间");
            }
            times.add(time);
        }
        record.setAlternativeTimes(times.stream().map(LocalDateTime::toString).collect(Collectors.joining(",")));
    }

    static List<LocalDateTime> choices(InterviewRecord record) {
        if (!"PENDING_CONFIRM".equals(record.getStatus()) || record.getAlternativeTimes() == null
                || record.getAlternativeTimes().isBlank()) return List.of();
        List<LocalDateTime> times = new ArrayList<>();
        times.add(record.getInterviewTime());
        for (String value : record.getAlternativeTimes().split(",")) times.add(LocalDateTime.parse(value));
        return times.stream().sorted().toList();
    }

    static void choose(InterviewRecord record, String selected) {
        var choices = choices(record);
        if (choices.isEmpty() && selected == null) return;
        LocalDateTime time = parse(selected);
        if (!choices.contains(time) || !time.isAfter(LocalDateTime.now())) {
            throw new BusinessException(400, "请从本轮邀约中选择尚未开始的时间");
        }
        record.setInterviewTime(time);
        record.setAlternativeTimes("");
    }

    static LocalDateTime parse(String raw) {
        if (raw == null || raw.isBlank()) throw new BusinessException(400, "请选择面试时间");
        try {
            return LocalDateTime.parse(raw.replace(' ', 'T')).withNano(0);
        } catch (DateTimeParseException invalid) {
            throw new BusinessException(400, "面试时间格式错误");
        }
    }
}
