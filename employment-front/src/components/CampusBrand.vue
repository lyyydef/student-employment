<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { TopRight } from '@element-plus/icons-vue'

withDefaults(defineProps<{ to?: string; compact?: boolean }>(), { to: '/' })
</script>

<template>
  <router-link :to="to" class="campus-brand" :class="{ 'is-compact': compact }" aria-label="校园直聘首页">
    <span class="brand-mark" aria-hidden="true"><TopRight /></span>
    <span class="brand-name">校园直聘</span>
  </router-link>
</template>

<style scoped>
.campus-brand {
  display: inline-flex;
  align-items: center;
  gap: 11px;
  color: inherit;
  flex: none;
  text-decoration: none;
}
.brand-mark {
  width: 39px;
  height: 39px;
  display: grid;
  place-items: center;
  border-radius: 11px;
  background: var(--career-highlight);
  color: var(--career-on-highlight);
}
.brand-mark svg { width: 23px; height: 23px; }
.brand-name { font-size: 18px; font-weight: 760; letter-spacing: .045em; white-space: nowrap; }
.is-compact .brand-mark { width: 33px; height: 33px; border-radius: 9px; }
.is-compact .brand-mark svg { width: 19px; height: 19px; }
.is-compact .brand-name { font-size: 16px; }
</style>
