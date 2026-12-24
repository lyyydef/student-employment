/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service.match;

import java.util.List;
import java.util.regex.Pattern;

public record MatchProfile(String major, List<Pattern> skillPatterns) { }
