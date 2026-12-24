<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { TopRight } from '@element-plus/icons-vue'
import CampusBrand from '@/components/CampusBrand.vue'
import { useUserStore } from '@/stores/user'
import { HOME_BY_ROLE } from '@/constants'

const route = useRoute()
const userStore = useUserStore()
const dashboard = computed(() => userStore.roleKey ? HOME_BY_ROLE[userStore.roleKey] : '/login')
const isHome = computed(() => route.path === '/')
const isJobs = computed(() => route.path === '/jobs' || route.path.startsWith('/jobs/'))
const isEvents = computed(() => route.path === '/events' || route.path.startsWith('/events/'))
</script>

<template>
  <div class="portal">
    <header class="topbar">
      <div class="career-wrap bar-wrap">
        <CampusBrand />
        <nav class="nav" aria-label="网站导航">
          <router-link to="/" :aria-current="isHome && !route.hash ? 'page' : undefined">首页</router-link>
          <router-link to="/jobs" :aria-current="isJobs ? 'page' : undefined">职位大厅</router-link>
          <router-link to="/events" :aria-current="isEvents ? 'page' : undefined">校招日历</router-link>
          <router-link v-if="!userStore.hasRole(['STUDENT'])" to="/recruit"
                       :aria-current="route.path === '/recruit' ? 'page' : undefined">企业招聘</router-link>
        </nav>
        <div class="actions">
          <template v-if="userStore.isLoggedIn">
            <span class="uname">{{ userStore.displayName }}</span>
            <router-link class="nav-cta" :to="dashboard">进入工作台 <TopRight aria-hidden="true" /></router-link>
          </template>
          <template v-else>
            <router-link class="nav-login" to="/login">登录</router-link>
            <router-link class="nav-cta" to="/login?mode=register">注册 <TopRight aria-hidden="true" /></router-link>
          </template>
        </div>
      </div>
    </header>

    <main class="portal-main">
      <router-view :key="isJobs ? route.path : undefined" />
    </main>

    <footer class="portal-footer">
      <div class="career-wrap footer-wrap">
        <CampusBrand compact />
        <span>© 2026 lyyydef</span>
        <nav class="footer-links" aria-label="页脚链接">
          <router-link to="/help">帮助中心</router-link>
          <router-link to="/help#about">关于与源码</router-link>
          <router-link to="/jobs">浏览职位 <TopRight aria-hidden="true" /></router-link>
        </nav>
      </div>
    </footer>
  </div>
</template>

<style scoped>
.portal {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--career-paper);
}
.topbar {
  position: sticky;
  top: 0;
  z-index: 20;
  color: #f7f8fb;
  background: var(--career-night);
  --career-focus: var(--career-highlight);
  border-bottom: 1px solid #ffffff16;
}
.bar-wrap {
  height: 71px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 24px;
}
.nav, .actions { display: flex; align-items: center; gap: clamp(16px, 2.9vw, 42px); }
.nav a {
  position: relative;
  display: grid;
  place-items: center;
  min-height: 48px;
  color: var(--career-on-night-muted);
  font-weight: 550;
  white-space: nowrap;
}
.nav a:hover, .nav a[aria-current] { color: #fff; }
.nav a[aria-current]::after {
  content: '';
  position: absolute;
  bottom: 3px;
  left: 50%;
  width: 14px;
  height: 2px;
  border-radius: 4px;
  background: var(--career-highlight);
  transform: translateX(-50%);
}
.actions { gap: 21px; }
.nav-login { color: #ecf0f7; white-space: nowrap; }
.nav-login:hover { color: var(--career-highlight); }
.nav-cta {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 42px;
  padding: 0 14px;
  border: 1px solid #ffffff42;
  border-radius: 9px;
  background: #ffffff09;
  color: #f7f8fb;
  font-weight: 650;
  white-space: nowrap;
}
.nav-cta:hover { background: var(--career-highlight); border-color: var(--career-highlight); color: var(--career-on-highlight); }
.nav-cta svg, .footer-links svg { width: 15px; height: 15px; }
.uname { max-width: 110px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--career-on-night-muted); }
.portal-main { flex: 1; }
.portal-footer { background: var(--career-night); color: #f7f8fb; --career-focus: var(--career-highlight); }
.footer-wrap { min-height: 110px; display: flex; align-items: center; flex-wrap: wrap; gap: 10px 19px; padding-block: 18px; }
.footer-wrap > span { color: var(--career-on-night-muted); font-size: 13px; }
.footer-links { flex-basis: 100%; display: flex; align-items: center; flex-wrap: wrap; gap: 8px 21px; }
.footer-links a { display: inline-flex; align-items: center; gap: 6px; min-height: 32px; color: var(--career-highlight); font-size: 14px; }
.footer-links a:hover { text-decoration: underline; text-underline-offset: 4px; }
@media (max-width: 720px) {
  .bar-wrap { height: auto; min-height: 65px; flex-wrap: wrap; gap: 0 12px; padding-top: 11px; }
  .nav { order: 3; width: 100%; justify-content: center; gap: 28px; }
  .nav a { min-height: 43px; }
  .actions { gap: 13px; }
  .uname { display: none; }
  .footer-wrap { min-height: 88px; }
}
</style>
