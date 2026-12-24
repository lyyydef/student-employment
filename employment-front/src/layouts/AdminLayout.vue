<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import AppShell from './AppShell.vue'
import { adminMenu } from '@/router/workspaceMenus'
</script>

<template>
  <AppShell :menus="adminMenu" bell-to="/admin/notifications" />
</template>
