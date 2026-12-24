<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import AppShell from './AppShell.vue'
import { enterpriseMenu } from '@/router/workspaceMenus'
</script>

<template>
  <AppShell
    :menus="enterpriseMenu"
    show-bell
    bell-to="/enterprise/notifications"
  />
</template>
