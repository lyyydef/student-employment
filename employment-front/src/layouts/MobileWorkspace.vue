<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed } from 'vue'
import { aiAssistantOpen } from '@/composables/aiAssistantPanel'
import { useRoute, useRouter } from 'vue-router'
import type { RoleKey } from '@/types/api'
import { adminMenu, enterpriseMenu, teacherMenu } from '@/router/workspaceMenus'

const props = defineProps<{ role: RoleKey }>()
const route = useRoute()
const router = useRouter()
const menu = computed(() => props.role === 'COMPANY' ? enterpriseMenu : props.role === 'ADMIN' ? adminMenu : props.role === 'TEACHER' ? teacherMenu : [])
const activeSection = computed(() => menu.value.find((item) =>
  route.path === '/m' + item.path || route.path.startsWith('/m' + item.path + '/'),
)?.path)
const tablePage = computed(() => /^\/m\/(?:enterprise\/(?:jobs|candidates|interviews|offers|events)|admin\/(?:companies|jobs|events|users)|applications)$/.test(route.path))

function openSection({ name, disabled }: { name: number | string; disabled: boolean }) {
  if (!disabled && typeof name === 'string') void router.push('/m' + name)
}

function goBack() {
  if (router.options.history.state.back) router.back()
  else void router.replace('/m/profile')
}
</script>

<template>
  <div class="mobile-workspace">
    <van-nav-bar :title="String(route.meta.title || '工作台')" left-arrow right-text="我的"
                 @click-left="goBack">
      <template #right>
        <button v-if="role !== 'TEACHER'" type="button" class="nav-action" aria-label="AI 助手" @click="aiAssistantOpen=true">AI</button>
        <button type="button" class="nav-action" @click="router.push('/m/profile')">我的</button>
      </template>
    </van-nav-bar>
    <van-tabs v-if="menu.length" :active="activeSection" :swipe-threshold="3"
              aria-label="工作台导航" @click-tab="openSection">
      <van-tab v-for="item in menu" :key="item.path" :name="item.path" :title="item.label" />
    </van-tabs>
    <section class="mobile-workspace-content" :aria-label="String(route.meta.title || '工作台内容')">
      <p v-if="tablePage" class="table-tip">表格可左右滑动，查看完整信息和操作。</p>
      <router-view />
    </section>
  </div>
</template>

<style scoped>
.nav-action { border:0; background:none; padding:0 6px; min-height:40px; color:var(--career-ink); font-size:14px; }
.mobile-workspace {
  min-width: 0;
  --van-nav-bar-title-text-color: var(--career-ink);
  --van-nav-bar-icon-color: var(--career-ink);
  --van-nav-bar-text-color: var(--career-ink);
  --van-tabs-bottom-bar-color: var(--career-ink);
}
.mobile-workspace-content { min-width: 0; padding: 14px 12px 20px; }
.table-tip { margin: 0 0 10px; color: var(--career-muted); font-size: 12px; line-height: 1.55; }
.mobile-workspace-content :deep(.el-card),
.mobile-workspace-content :deep(.el-table) { max-width: 100%; min-width: 0; }
.mobile-workspace-content :deep(.el-table__body-wrapper .el-scrollbar__wrap) { overscroll-behavior-inline: contain; }
.mobile-workspace-content :deep(.el-table .el-table-fixed-column--right),
.mobile-workspace-content :deep(.el-table .el-table-fixed-column--left) { position: static !important; }
.mobile-workspace-content :deep(.el-table .el-scrollbar__bar.is-horizontal) { opacity: 1; }
.mobile-workspace-content :deep(.el-pagination) { flex-wrap: wrap; gap: 5px; white-space: normal; }
.mobile-workspace-content :deep(.el-table__expanded-cell) { padding: 12px; }
</style>

<style>
@media (max-width: 767px) {
  .el-overlay .el-dialog { max-width: calc(100% - 24px); margin-inline: auto; }
  .el-overlay .el-message-box { max-width: calc(100% - 24px); }
  .el-overlay .el-drawer.rtl, .el-overlay .el-drawer.ltr { width: 100% !important; }
}
</style>
