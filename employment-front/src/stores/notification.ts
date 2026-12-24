/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { notificationsApi } from '@/api/notification'
import { onWsNotification } from '@/composables/useWebSocket'
import { useUserStore } from '@/stores/user'
import { chatApi } from '@/api/hiring'

/**
 * 🎤 红点数据管道（三层）
 *
 * ① **REST 基线**：登录后拉一次 `/notifications/unread-count`，拿到可靠初始值；
 * ② **WS 只当"敲门"**：推送到了就回拉一次校准。WS 帧里其实带了未读数，
 *    但通信协议不保证（API文档 §12.2 一度写"固定为 0"），所以**绝不直接采用**——
 *    这样即使后端将来改了推送内容，前端也不用动；
 * ③ **已读同步**：通知中心标记已读后调用 refresh()，顶栏徽章即时减一。
 *
 * WS 消息丢失不丢数据：通知本体已落库，重新拉列表即可补齐。
 */
export const useNotificationStore = defineStore('notification', () => {
  const unread = ref(0)
  const chatUnread = ref(0)
  let revision = 0
  /** 幂等绑定标记：多个布局重复调用 listen() 不会重复注册回调 */
  let bound = false
  let dispose: (() => void) | null = null
  const userStore = useUserStore()

  /** 拉取未读数（静默，红点非关键路径） */
  async function refresh() {
    const current = ++revision
    if (!userStore.isLoggedIn) {
      unread.value = 0
      chatUnread.value = 0
      return
    }
    try {
      const [res, count] = await Promise.all([
        notificationsApi.unreadCount(),
        userStore.hasRole(['STUDENT','COMPANY']) ? chatApi.unread().catch(() => chatUnread.value) : 0,
      ])
      if (current !== revision) return
      unread.value = res?.unreadCount ?? 0
      chatUnread.value = count
    } catch {
      /* 静默：失败时保留上一次的值，不清零（避免红点闪烁） */
    }
  }

  /** 布局层挂载时调用一次；重复调用安全（幂等） */
  function listen() {
    if (bound) return
    bound = true
    dispose = onWsNotification(() => {
      // 🎤 收到推送只做一次回拉，不信任推送负载里的 unreadCount
      refresh()
    })
  }

  /** 登出或卸载时解绑，防止残留回调跨账号触发 */
  function stop() {
    revision++
    chatUnread.value = 0
    dispose?.()
    dispose = null
    bound = false
  }

  const hasUnread = computed(() => unread.value > 0)

  return { unread, chatUnread, hasUnread, refresh, listen, stop }
})
