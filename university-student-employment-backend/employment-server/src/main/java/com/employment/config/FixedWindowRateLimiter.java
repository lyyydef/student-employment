/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 内存固定窗口限流器：登录/投递/邀约等高频接口每分钟最多 N 次，超限返回 429
 * （方案 V7 第六章；单机课程项目够用，生产可换 Redis 令牌桶）
 *
 * ⚠️ 修复记录：原实现 windows Map 只增不减，长期运行后 key（IP+方法+路径组合）
 *   无限增长导致内存泄漏。现增加定时清理：移除超过 2 分钟未活跃的窗口，
 *   与 TokenBlacklist 的清理策略对齐。
 */
@Slf4j
@Component
public class FixedWindowRateLimiter {

    private static class Window {
        final long windowStartMillis;
        final AtomicInteger count = new AtomicInteger(0);

        Window(long windowStartMillis) {
            this.windowStartMillis = windowStartMillis;
        }
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    /**
     * @return true 放行；false 已超限
     */
    public boolean tryAcquire(String key, int maxPerMinute) {
        long now = System.currentTimeMillis();
        long windowStart = now / 60_000 * 60_000;
        Window window = windows.compute(key, (k, old) -> {
            if (old == null || old.windowStartMillis != windowStart) {
                return new Window(windowStart);
            }
            return old;
        });
        return window.count.incrementAndGet() <= maxPerMinute;
    }

    /**
     * 定时清理超过 2 分钟未活跃的窗口，防止 key 无限增长导致内存泄漏
     */
    @Scheduled(fixedRate = 120_000)
    public void cleanStaleWindows() {
        long staleThreshold = System.currentTimeMillis() - 120_000;
        int removed = 0;
        var it = windows.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (entry.getValue().windowStartMillis < staleThreshold) {
                it.remove();
                removed++;
            }
        }
        if (removed > 0) {
            log.debug("清理过期限流窗口: removed={}, remaining={}", removed, windows.size());
        }
    }
}