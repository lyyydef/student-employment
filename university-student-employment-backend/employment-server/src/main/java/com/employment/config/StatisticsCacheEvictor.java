/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 看板缓存主动失效器
 *
 * 🎤 答辩可讲（为什么要有这个类）：
 *   `StatisticsService` 的五个统计方法都带 `@Cacheable`，而看板数字
 *   依赖"职位审核、企业审核、用户封禁、投递状态流转"这些写操作的结果。
 *   如果只在读侧加缓存、写侧不管，管理员**刚审核完一个职位，看板数字还是旧的**，
 *   最长要等 TTL 才更新——演示现场这就是个显眼的错。
 *
 *   把失效逻辑收敛到这一个组件，而不是在十几个写方法上散落 `@CacheEvict`：
 *   ① 一处可查：想确认"哪些写操作会刷新看板"，看谁调用了 `evictAll()` 即可；
 *   ② 不易漏：新增写方法时只需在合适位置调一次，语义直白；
 *   ③ 可日志：每次失效都能打一行日志，排查"看板为什么变了/没变"很方便。
 *
 *   注意：这里**不**去碰 `hotJobs` 之外的东西，也不做分布式失效
 *   （本项目是单机本地缓存）；若将来上 Redis，只需换掉这里的两处调用。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StatisticsCacheEvictor {

    private final CacheManager cacheManager;

    /**
     * 清空统计看板相关缓存。
     * 在"会影响看板数字"的写操作成功后调用。
     */
    public void evictAll() {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    clearAll();
                }
            });
            return;
        }
        clearAll();
    }

    private void clearAll() {
        evict(CacheConfig.CACHE_STATISTICS);
        evict(CacheConfig.CACHE_HOT_JOBS);
    }

    /** 只清统计（不涉及职位热度时更轻量） */
    public void evictStatistics() {
        evict(CacheConfig.CACHE_STATISTICS);
    }

    private void evict(String name) {
        Cache cache = cacheManager.getCache(name);
        if (cache != null) {
            cache.clear();
            log.debug("已清空看板缓存: {}", name);
        }
    }
}
