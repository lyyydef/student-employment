<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import AppShell from './AppShell.vue'
const menus = [
  { path: '/student/dashboard', label: '工作台', icon: 'House' },
  { path: '/student/resume', label: '简历管理', icon: 'Document' },
  { path: '/student/jobs', label: '职位大厅', icon: 'Search' },
  { path: '/student/career', label: '求职管理', icon: 'Star' },
  {
    path: '/student/match', label: '求职助手', icon: 'Aim',
    tabs: [
      { path: '/student/match', label: '智能匹配' },
      { path: '/student/agent', label: 'AI 求职助手' },
    ],
  },
  { path: '/student/offers', label: '录用与入职', icon: 'DocumentChecked' },
  {
    path: '/student/applications', label: '投递与沟通', icon: 'Promotion',
    tabs: [
      { path: '/student/applications', label: '我的投递' },
      { path: '/student/chat', label: '招聘沟通' },
    ],
  },
  {
    path: '/student/calendar', label: '日历与活动', icon: 'Calendar',
    tabs: [
      { path: '/student/calendar', label: '求职日历' },
      { path: '/student/events', label: '我的活动' },
    ],
  },
  { path: '/student/notifications', label: '通知中心', icon: 'Bell' },
]
</script>

<template>
  <AppShell
    :menus="menus"
    show-bell
    bell-to="/student/notifications"
  />
</template>
