/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
package com.employment.service;

import com.employment.mapper.JwtRevocationMapper;
import com.employment.security.TokenBlacklist;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "mysqlTests", matches = "true")
class MySqlJwtRevocationTest extends DatabaseServiceFixture {
    @Override boolean mysql() { return true; }

    @Test void concurrentConsumptionOnlySucceedsOnceAndRevocationSurvivesNewInstances() throws Exception {
        var mapper = session.getMapper(JwtRevocationMapper.class);
        var store = new TokenBlacklist(mapper);
        long expires = System.currentTimeMillis() + 60_000L;
        String key = "a".repeat(64);
        var consumed = new AtomicInteger();
        assertThat(race(8, i -> {
            if (store.revokeToken(key, expires)) consumed.incrementAndGet();
            return null;
        })).containsOnlyNulls();
        assertThat(consumed.get()).isEqualTo(1);
        assertThat(new TokenBlacklist(mapper).isRevoked(key, null)).isTrue();

        store.revokeSession("same-session", expires);
        var restarted = new TokenBlacklist(mapper);
        assertThat(restarted.isRevoked("b".repeat(64), "same-session")).isTrue();
        assertThat(restarted.isRevoked("b".repeat(64), "another-session")).isFalse();
    }

    @Test void expiredRevocationsAreRemoved() {
        var mapper = session.getMapper(JwtRevocationMapper.class);
        var store = new TokenBlacklist(mapper);
        String key = "c".repeat(64);
        store.revokeToken(key, System.currentTimeMillis() - 1);
        assertThat(store.isRevoked(key, null)).isFalse();
        store.cleanExpired();
        assertThat(count("SELECT COUNT(*) FROM jwt_revocation")).isZero();
    }
}
