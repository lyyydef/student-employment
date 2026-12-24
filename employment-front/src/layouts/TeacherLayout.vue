<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import AppShell from './AppShell.vue'
import { teacherMenu } from '@/router/workspaceMenus'
</script>

<template>
  <AppShell :menus="teacherMenu" show-bell bell-to="/teacher/notifications" />
</template>
