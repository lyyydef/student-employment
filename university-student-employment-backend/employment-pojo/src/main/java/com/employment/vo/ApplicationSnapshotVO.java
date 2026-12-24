/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.vo;
import java.time.LocalDateTime;
import java.util.List;
import com.employment.entity.*;
public record ApplicationSnapshotVO(Long applicationId, boolean snapshotAvailable, LocalDateTime capturedAt, ResumeVersionVO version, Student student, Job job, String companyName) {}
