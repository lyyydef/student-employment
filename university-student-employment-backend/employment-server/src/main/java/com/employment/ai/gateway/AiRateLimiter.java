/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.ai.gateway;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * 滑动窗口限流：每用户 N 次/分钟（内存实现，单机部署足够）
 *
 * 🎤 答辩可讲：复用后端统一错误码 429 语义，前端错误码映射表已备好文案
 * （"操作过于频繁，请稍后再试"），因此 AI 限流对用户而言与其他限流同构。
 *
 * 与项目既有 FixedWindowRateLimiter 的区别：这里用**滑动窗口**而非固定窗口——
 * AI 调用是"突发且昂贵"的，固定窗口在窗口边界可被两倍速率击穿，
 * 而 AI 端点直接映射真金白银的 token 成本，值得用更严格的策略。
 *
 * ⚠️ 修复记录：原实现 windows Map 只增不减，已不再活跃的用户的 Deque 不会被移除，
 *   长期运行后内存持续增长。现增加定时清理：移除窗口为空的用户 Deque。
 */
@Slf4j
@Component
public class AiRateLimiter {

    private final Map<Long, Deque<Long>> windows = new ConcurrentHashMap<>();

    /** 窗口长度：1 分钟 */
    private static final long WINDOW_MILLIS = 60_000L;

    /**
     * 尝试获取一次配额
     *
     * @param userId         用户 ID
     * @param limitPerMinute 每分钟上限
     * @return true 允许；false 超限
     */
    public boolean tryAcquire(Long userId, int limitPerMinute) {
        if (userId == null) {
            return false;
        }
        if (limitPerMinute <= 0) {
            return true;
        }
        long now = System.currentTimeMillis();
        Deque<Long> queue = windows.computeIfAbsent(userId, key -> new ConcurrentLinkedDeque<>());
        synchronized (queue) {
            // 逐出窗口外的旧记录（deque 按时间递增，遇到未过期的即可停止）
            Iterator<Long> it = queue.iterator();
            while (it.hasNext()) {
                if (now - it.next() > WINDOW_MILLIS) {
                    it.remove();
                } else {
                    break;
                }
            }
            if (queue.size() >= limitPerMinute) {
                return false;
            }
            queue.addLast(now);
            return true;
        }
    }

    /** 供管理端/自检查看当前在限流表里的用户数（防止 Map 无限增长时便于观测） */
    public int trackedUsers() {
        return windows.size();
    }

    /**
     * 定时清理窗口为空的用户 Deque，防止已不再活跃的用户条目无限堆积
     */
    @Scheduled(fixedRate = 120_000)
    public void cleanStaleUsers() {
        long now = System.currentTimeMillis();
        int removed = 0;
        var it = windows.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            Deque<Long> queue = entry.getValue();
            synchronized (queue) {
                Iterator<Long> qIt = queue.iterator();
                while (qIt.hasNext()) {
                    if (now - qIt.next() > WINDOW_MILLIS) {
                        qIt.remove();
                    } else {
                        break;
                    }
                }
                if (queue.isEmpty()) {
                    it.remove();
                    removed++;
                }
            }
        }
        if (removed > 0) {
            log.debug("清理不活跃 AI 限流用户: removed={}, remaining={}", removed, windows.size());
        }
    }
}