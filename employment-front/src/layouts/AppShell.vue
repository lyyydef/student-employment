<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { Bell, SwitchButton, User } from '@element-plus/icons-vue'
import { useRoute, useRouter } from 'vue-router'
import { authApi } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { useNotificationStore } from '@/stores/notification'
import { closeWs } from '@/composables/useWebSocket'
import { ROLE_LABEL } from '@/constants'
import AppIcon from '@/components/AppIcon.vue'
import CampusBrand from '@/components/CampusBrand.vue'
import PhoneBindingDialog from '@/components/PhoneBindingDialog.vue'
import AccountPasswordDialog from '@/components/AccountPasswordDialog.vue'

type WorkspaceLink = { path: string; label: string }
type WorkspaceMenuItem = WorkspaceLink & { icon: string; tabs?: WorkspaceLink[] }

/**
 * 🎤 答辩可讲：三端（学生 / 企业 / 管理）的骨架布局 95% 相同——
 * 三端共享侧边栏主题和页头，按角色配置菜单与通知入口。
 * 因此抽成一个 AppShell，三个布局文件退化为十几行的"配置声明"，
 * 后续调整页头（加面包屑、加 AI 助手入口）只改一处，三端同时生效。
 * —— 这是"识别共性、收敛差异"的重构判断，也是避免 3 份复制粘贴的标准动作。
 *
 * 🔔 红点管道在这里挂载（而不是各页面）：布局是整个已登录会话的常驻外壳，
 *    挂一次即可保证三端、所有子路由都能实时收到红点更新。
 */
const props = withDefaults(
  defineProps<{
    menus: WorkspaceMenuItem[]
    /** 是否显示通知铃铛（管理端不是通知接收方，按角色裁剪功能） */
    showBell?: boolean
    /** 点击铃铛跳转的目标（学生端→通知中心；企业端→候选人管理） */
    bellTo?: string
  }>(),
  { showBell: true, bellTo: '/student/notifications' },
)

const isChatLink = (item: WorkspaceLink) => item.path.endsWith('/chat')
const includesChat = (item: WorkspaceMenuItem) => isChatLink(item) || item.tabs?.some(isChatLink)

const router = useRouter()
const route = useRoute()
const activeMenu = computed(() => props.menus.find((item) =>
  item.path === route.path || item.tabs?.some((tab) => tab.path === route.path),
))
const userStore = useUserStore()
const notifStore = useNotificationStore()
const showPhoneBinding = ref(false)
const passwordDialog = ref<'change' | 'request' | null>(null)
const canBindPhone = computed(() => userStore.hasRole(['STUDENT', 'COMPANY']))

onMounted(() => {
  if (!props.showBell) return
  notifStore.refresh()
  notifStore.listen() // 🎤 幂等绑定：WS 推送到达即回拉未读数
})

const roleLabel = computed(() => (userStore.roleKey ? ROLE_LABEL[userStore.roleKey] : ''))

async function handleLogout() {
  try {
    await authApi.logout()
  } catch {
    /* 幂等清理：登出失败也必须清本地凭证 */
  }
  endSession()
}

function endSession() {
  userStore.clearAuth()
  notifStore.stop()
  closeWs() // 🎤 登出同步断开 WS，防止残连接继续接收
  router.push('/login')
}
</script>

<template>
  <el-container class="shell">
    <el-aside :width="'220px'" class="aside">
      <div class="workspace-brand">
        <CampusBrand compact />
      </div>
      <el-menu router :default-active="activeMenu?.path ?? route.path" class="menu">
        <el-menu-item v-for="m in menus" :key="m.path" :index="m.path">
          <AppIcon :name="m.icon" :size="16"/>
          <span>{{ m.label }}</span>
          <span v-if="includesChat(m) && notifStore.chatUnread" class="chat-count">{{ notifStore.chatUnread }}</span>
        </el-menu-item>
      </el-menu>
    </el-aside>

    <el-container>
      <el-header class="header" height="60px">
        <div class="crumb">
          <span v-if="!route.path.endsWith('/dashboard')" class="page-role">工作台</span>
          <span class="page-title">{{ route.meta.title || '工作台' }}</span>
        </div>
        <div class="actions">
          <!-- 🔔 通知铃铛：未读数来自 stores/notification（WS 推送 → 回拉校准） -->
          <el-badge
            v-if="showBell"
            :value="notifStore.unread"
            :hidden="!notifStore.hasUnread"
            :max="99"
            class="bell"
          >
            <el-button link :icon="Bell" aria-label="通知" @click="router.push(bellTo)" />
          </el-badge>
          <el-dropdown>
            <span class="user">
              <el-icon><User /></el-icon>
              {{ userStore.displayName || '未登录' }}
              <el-tag size="small" effect="plain" class="role">{{ roleLabel }}</el-tag>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>{{ userStore.profile?.username }}</el-dropdown-item>
                <el-dropdown-item v-if="canBindPhone" @click="showPhoneBinding = true">
                  登录手机号
                </el-dropdown-item>
                <el-dropdown-item @click="passwordDialog = 'change'">修改密码</el-dropdown-item>
                <el-dropdown-item @click="passwordDialog = 'request'">申请重置密码</el-dropdown-item>
                <el-dropdown-item divided :icon="SwitchButton" @click="handleLogout">
                  退出登录
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>

      <el-main class="main">
        <nav v-if="activeMenu?.tabs" class="workspace-tabs" :aria-label="activeMenu.label">
          <router-link
            v-for="tab in activeMenu.tabs"
            :key="tab.path"
            :to="tab.path"
            exact-active-class="is-current"
          >
            {{ tab.label }}
            <span v-if="isChatLink(tab) && notifStore.chatUnread" class="chat-count">
              {{ notifStore.chatUnread }}
            </span>
          </router-link>
        </nav>
        <router-view v-slot="{ Component, route }">
          <component :is="Component" :key="route.path" />
        </router-view>
        <footer v-if="canBindPhone" class="workspace-help">
          <router-link to="/help">帮助中心</router-link>
        </footer>
      </el-main>
    </el-container>
    <PhoneBindingDialog v-if="canBindPhone" v-model="showPhoneBinding" />
    <AccountPasswordDialog v-model="passwordDialog" :account="userStore.profile?.username" @updated="endSession" />
  </el-container>
</template>

<style scoped lang="scss">
.shell {
  height: 100vh;
}

.aside {
  background: var(--career-night);
  overflow-x: hidden;
}

.workspace-brand {
  color: #fff;
  padding: 22px 16px 19px;
  margin: 0 10px 12px;
  border-bottom: 1px solid #ffffff16;
}

.menu {
  border-right: none;
  background: transparent;
  padding-inline: 10px;

  :deep(.el-menu-item) {
    position: relative;
    color: var(--career-on-night-muted);
    height: 43px;
    padding-inline: 13px;
    margin-bottom: 4px;
    border-radius: 8px;

    &:hover {
      background: #ffffff0d;
      color: #fff;
    }

    &.is-active {
      color: #fff;
      background: #ffffff12;
      font-weight: 600;

      &::before {
        content: '';
        position: absolute;
        left: 0;
        top: 13px;
        bottom: 13px;
        width: 3px;
        border-radius: 0 3px 3px 0;
        background: var(--career-highlight);
      }
    }

    &:focus-visible {
      outline: 2px solid var(--career-highlight);
      outline-offset: -2px;
    }
  }

  .el-icon {
    font-size: 16px;
  }
}

.header {
  @include flex-between;
  background: #fff;
  border-bottom: 1px solid $border;

  .crumb { display: flex; align-items: center; gap: 11px; }

  .page-role {
    color: var(--career-muted);
    font-size: 12px;
    padding-right: 11px;
    border-right: 1px solid var(--career-line);
  }

  .page-title {
    font-size: 15px;
    font-weight: 600;
    color: $ink;
  }
}

.actions {
  display: flex;
  align-items: center;
  gap: 18px;
}
.chat-count { margin-left: auto; background: $status-red; color: white; padding: 2px 6px; line-height: 1.3; border-radius: 16px; font-size: 12px; }

.bell :deep(.el-badge__content) {
  border: none;
}

.user {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  color: $ink;
  cursor: pointer;
  outline: none;
}

.role {
  margin-left: 2px;
}

.main {
  background: var(--career-paper);
  padding: 20px;
  overflow-y: auto;
}
.workspace-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 16px;
  margin-bottom: 16px;
  border-bottom: 1px solid var(--career-line);
}

.workspace-tabs a {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px 10px;
  border-bottom: 2px solid transparent;
  margin-bottom: -1px;
  color: var(--career-muted);
  text-decoration: none;
  font-size: 14px;

  &:hover { color: var(--career-ink); }
  &:focus-visible {
    outline: 2px solid var(--el-color-primary);
    outline-offset: -2px;
    border-radius: 4px;
  }
  &.is-current {
    color: var(--el-color-primary);
    border-bottom-color: currentColor;
    font-weight: 600;
  }
}

.workspace-help {
  margin-top: 20px;
  padding: 12px 0 6px;
  color: var(--career-muted);
  font-size: 14px;
}
.workspace-help a { text-decoration: underline; text-underline-offset: 3px; }
</style>
