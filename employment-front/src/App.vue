<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { defineAsyncComponent, onMounted, onBeforeUnmount } from 'vue'
import { useRoute } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { authApi } from '@/api/auth'
import { connectWs, closeWs } from '@/composables/useWebSocket'
import zhCn from 'element-plus/es/locale/lang/zh-cn'

/**
 * 应用根组件
 *
 * 🎤 答辩可讲：这里是「会话自愈」的两个落点——
 * ① 刷新页面后校验凭证：localStorage 里有 token 就拉一次 /auth/me，
 *    既确认 token 仍有效（失效会走 401 刷新队列），又顺带同步
 *    企业审核状态等会变化的资料（登录时签发的 UserVO 可能已过期）；
 * ② 顺带重建 WebSocket：刷新会丢失 WS 连接，这里按当前 token 重连。
 *
 * AI 求职助手浮窗挂在 <router-view> 之外 —— 保证**三端常驻 + 全局唯一实例**
 * （前端开发方案 §三/§六 的要求）。它是三个 AI 能力里唯一需要跨页面存活的那个：
 * 路由跳转不重建实例，对话上下文与流式状态都不会丢。
 */
const userStore = useUserStore()
const route = useRoute()
const AiAssistant = defineAsyncComponent(() => import('@/components/AiAssistant.vue'))

onMounted(async () => {
  if (!userStore.isLoggedIn) return
  connectWs(localStorage.getItem('accessToken') ?? '')
  try {
    userStore.setProfile(await authApi.me({ silent: true }))
  } catch {
    /* token 彻底失效时由 request 层的刷新队列统一处理（清凭证 + 跳登录） */
  }
})

onBeforeUnmount(() => {
  closeWs()
})
</script>

<template>
  <el-config-provider :locale="zhCn">
    <router-view />
    <AiAssistant v-if="route.name !== 'demo-sms' && userStore.roleKey !== 'TEACHER'" />
  </el-config-provider>
</template>
