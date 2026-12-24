<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { MOBILE_HOME_BY_ROLE } from '@/constants'
import { useUserStore } from '@/stores/user'

const route = useRoute()
const router = useRouter()
const user = useUserStore()

const showTabbar = computed(() => route.path !== '/m/login')
const student = computed(() => user.roleKey === 'STUDENT')
const manages = computed(() => user.roleKey === 'COMPANY' || user.roleKey === 'ADMIN' || user.roleKey === 'TEACHER')
const workspace = computed(() => user.roleKey ? MOBILE_HOME_BY_ROLE[user.roleKey] : '/m/profile')
const onJobDetail = computed(() => /^\/m\/jobs\/\d+$/.test(route.path))
const tabs = computed(() => [
  { name: 'home', to: '/m/home', icon: 'home-o', label: '首页' },
  { name: 'jobs', to: '/m/jobs', icon: 'search', label: '职位' },
  ...(student.value ? [{ name: 'match', to: '/m/match', icon: 'aim', label: '匹配' }] : []),
  ...(manages.value
    ? [{ name: 'workspace', to: workspace.value, icon: 'apps-o', label: '工作台' }]
    : [{ name: 'events', to: '/m/events', icon: 'calendar-o', label: '活动' }]),
  { name: 'profile', to: '/m/profile', icon: 'user-o', label: '我的' },
])
const active = computed(() => {
  const path = route.path
  if (path.startsWith('/m/jobs') || path.startsWith('/m/companies/')) return 'jobs'
  if (path === '/m/match') return 'match'
  if (path.startsWith('/m/events') || path === '/m/my-events') return 'events'
  if (/^\/m\/(enterprise|admin|teacher)\//.test(path)) return 'workspace'
  if (['/m/profile', '/m/workbench', '/m/resume', '/m/insight', '/m/applications', '/m/notifications', '/m/career', '/m/chat', '/m/calendar', '/m/agent', '/m/offers'].includes(path)) return 'profile'
  return 'home'
})
const activeIndex = computed(() => Math.max(0, tabs.value.findIndex((tab) => tab.name === active.value)))
</script>

<template>
  <div class="mobile" :class="{ 'has-tabbar': showTabbar }">
    <router-view :key="onJobDetail ? route.path : undefined" />

    <footer v-if="showTabbar && !onJobDetail && route.path !== '/m/help'" class="mobile-help">
      <router-link to="/m/help">帮助中心</router-link>
    </footer>

    <van-tabbar v-if="showTabbar" class="mobile-tabbar" :model-value="tabs[activeIndex].name"
                fixed placeholder safe-area-inset-bottom aria-label="手机端导航">
      <span class="mobile-tab-highlight" aria-hidden="true"
            :style="{ '--tab-count': tabs.length, '--tab-offset': (activeIndex * 100) + '%' }" />
      <van-tabbar-item v-for="tab in tabs" :key="tab.name" :name="tab.name" :icon="tab.icon"
                       @click="router.push(tab.to)" @keydown.enter.prevent="router.push(tab.to)"
                       @keydown.space.prevent="router.push(tab.to)">
        {{ tab.label }}
      </van-tabbar-item>
    </van-tabbar>
  </div>
</template>

<style scoped lang="scss">
.mobile {
  min-height: 100vh;
  background: $bg-page;
}
.mobile-help {
  display: flex;
  min-height: 48px;
  align-items: center;
  margin-inline: 16px;
  border-top: 1px solid var(--career-line);
  color: var(--career-ink);
  font-size: 14px;
}
.mobile-help a { padding-block: 10px; text-decoration: underline; text-underline-offset: 3px; }

.mobile-tabbar {
  --van-tabbar-item-active-background: transparent;
  --van-tabbar-item-active-color: var(--career-on-highlight);
  --van-tabbar-item-text-color: var(--career-muted);

  :deep(.van-tabbar-item) {
    position: relative;
    z-index: 1;
    font-weight: 500;
    transition: color 160ms ease;
  }

  :deep(.van-tabbar-item--active) { font-weight: 700; }

  :deep(.van-tabbar-item:focus-visible) {
    outline: 2px solid var(--career-focus);
    outline-offset: -4px;
    border-radius: 13px;
  }
}

.mobile-tab-highlight {
  position: absolute;
  top: 4px;
  left: 0;
  width: calc(100% / var(--tab-count));
  height: calc(var(--van-tabbar-height, 50px) - 8px);
  display: grid;
  place-items: center;
  pointer-events: none;
  transform: translateX(var(--tab-offset));
  transition: transform 310ms cubic-bezier(.22, 1, .36, 1);

  &::before {
    content: '';
    width: min(74px, calc(100% - 10px));
    height: 100%;
    border-radius: 14px;
    background: var(--career-highlight);
    box-shadow: inset 0 1px 0 #ffffff55, 0 2px 5px #6b87051f;
  }
}

@media (prefers-reduced-motion: reduce) {
  .mobile-tab-highlight, .mobile-tabbar :deep(.van-tabbar-item) { transition: none; }
}
</style>
