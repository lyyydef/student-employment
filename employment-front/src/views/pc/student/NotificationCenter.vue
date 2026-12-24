<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import ListPagination from '@/components/ListPagination.vue'
import AccountPasswordDialog from '@/components/AccountPasswordDialog.vue'
import ListBatchBar from '@/components/ListBatchBar.vue'
import { useListBatch } from '@/composables/useListBatch'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Check, Refresh } from '@element-plus/icons-vue'
import { notificationTarget, notificationsApi, type NotificationVO } from '@/api/notification'
import { authApi } from '@/api/auth'
import { useNotificationStore } from '@/stores/notification'
import { useUserStore } from '@/stores/user'
import { closeWs } from '@/composables/useWebSocket'
import { formatFromNow, formatDate } from '@/utils/format'

/**
 * 通知中心
 *
 * 🎤 答辩可讲：这里体现了「WS 只敲门、REST 为准」的收口——
 *   ① 列表数据永远来自 `GET /notifications`（可靠数据源）；
 *   ② 标记已读后调用 `notifStore.refresh()`，顶栏红点即时减一，
 *      形成"列表 → 红点"的一致性闭环；
 *   ③ 页面挂载时同时 pull 一次未读数，避免用户在别的标签页读过之后
 *      回到这里红点还是旧值。
 *
 * 后端 `onlyUnread` 是 Boolean 参数，未传＝全部。
 */
const notifStore = useNotificationStore()
const router = useRouter()
const route = useRoute()
const userStore = useUserStore()
const passwordDialog = ref<'approved' | null>(null)
const mobile = computed(() => route.path.startsWith('/m/'))

const state = reactive({
  onlyUnread: false,
  pageNum: 1,
  pageSize: 20,
})
const list = ref<NotificationVO[]>([])
const total = ref(0)
const loading = ref(false)
const marking = ref(false)
const canReset = ref(false)

/** 当前页未读数（用于"全部已读"按钮的可用性判断） */
const unreadInPage = computed(() => list.value.filter((n) => !n.isRead).length)

async function fetchList() {
  loading.value = true
  try {
    const res = await notificationsApi.list({
      pageNum: state.pageNum,
      pageSize: state.pageSize,
      onlyUnread: state.onlyUnread || undefined,
    })
    list.value = res.list
    total.value = res.total
    canReset.value = res.list.some((item) => item.kind === 'PASSWORD_RESET')
      && await authApi.resetApproval().catch(() => false)
  } catch {
    list.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

async function markOne(n: NotificationVO) {
  if (!n.isRead) {
    try {
      await notificationsApi.markRead(n.id)
      n.isRead = 1
      notifStore.refresh()
    } catch {
      /* request 层已提示 */
    }
  }
  if (n.kind === 'PASSWORD_RESET' && canReset.value) {
    passwordDialog.value = 'approved'
    return
  }
  const target = notificationTarget(n, mobile.value, userStore.roleKey ?? 'STUDENT')
  if (target) router.push(target)
}

function endSession() {
  userStore.clearAuth()
  notifStore.stop()
  closeWs()
  void router.replace(mobile.value ? '/m/login' : '/login')
}
async function markAll() {
  if (!total.value) return
  marking.value = true
  try {
    await notificationsApi.readAll()
    list.value.forEach((n) => {
      n.isRead = 1
    })
    await notifStore.refresh()
    ElMessage.success('已全部标记为已读')
    // 在"仅看未读"筛选下，全部已读后列表应为空，需要重新拉取
    if (state.onlyUnread) fetchList()
  } catch {
    /* request 层已提示 */
  } finally {
    marking.value = false
  }
}

function toggleFilter() {
  state.pageNum = 1
  fetchList()
}

function changePageSize(size: number) {
  state.pageSize = size
  state.pageNum = 1
  void fetchList()
}

function changePage(p: number) {
  state.pageNum = p
  fetchList()
}

function refreshAll() {
  fetchList()
  notifStore.refresh()
}

onMounted(() => {
  fetchList()
  // 用户可能在别处读过通知，进页面时校准一次红点
  notifStore.refresh()
})

const batch = useListBatch(list, [
  { label: '标为已读', selectLabel: '未读', eligible: (item) => !item.isRead,
    apply: (item) => notificationsApi.markRead(item.id, true) },
], async () => {
  await Promise.all([fetchList(), notifStore.refresh()])
})
</script>

<template>
  <div class="notif-page">
    <AccountPasswordDialog v-model="passwordDialog" @updated="endSession" />
    <div class="toolbar">
      <div class="left">
        <h2>通知中心</h2>
        <span class="sub">
          共 {{ total }} 条
          <template v-if="notifStore.hasUnread">
            · 未读 <b class="accent">{{ notifStore.unread }}</b>
          </template>
        </span>
      </div>
      <div class="right">
        <el-checkbox v-model="state.onlyUnread" label="仅看未读" @change="toggleFilter" />
        <el-button
          :icon="Check"
          :loading="marking"
          :disabled="!notifStore.hasUnread || batch.pending.value"
          @click="markAll"
        >
          全部已读
        </el-button>
        <el-button :icon="Refresh" @click="refreshAll">刷新</el-button>
      </div>
    </div>

    <ListBatchBar :batch="batch" :disabled="loading || marking" />
    <el-card v-loading="loading || batch.pending.value" shadow="never" class="list-card">
      <div v-if="list.length" class="items">
        <div
          v-for="n in list"
          :key="n.id"
          class="item"
          :class="{ unread: !n.isRead }"
          @click="batch.active.value ? batch.toggleRow(n, !batch.selectedIds.value.includes(n.id)) : markOne(n)"
        >
          <el-checkbox v-if="batch.active.value" :aria-label="'选择通知 ' + n.id"
                       :model-value="batch.selectedIds.value.includes(n.id)" :disabled="n.isRead === 1 || batch.pending.value"
                       @click.stop @change="batch.toggleRow(n, $event === true)" />
          <span class="dot" :class="{ on: !n.isRead }" />
          <div class="body">
            <el-tag v-if="n.kind" size="small" effect="plain">{{ n.kind === 'PASSWORD_RESET' ? '密码重置' : '管理员私信' }}</el-tag>
            <p class="content">{{ n.content }}</p>
            <time class="time">{{ formatDate(n.createTime, true) }}</time>
          </div>
          <div class="tail">
            <el-tag v-if="!n.isRead" size="small" type="primary" effect="plain">未读</el-tag>
            <span v-else class="read-mark">已读</span>
            <el-button v-if="n.kind === 'PASSWORD_RESET' && canReset && !batch.active.value" link type="primary"
                       @click.stop="markOne(n)">设置新密码</el-button>
            <span v-else-if="notificationTarget(n, mobile, userStore.roleKey ?? 'STUDENT')" class="from-now">查看</span>
            <span class="from-now">{{ formatFromNow(n.createTime) }}</span>
          </div>
        </div>
      </div>

      <el-empty
        v-else-if="!loading"
        :description="state.onlyUnread ? '没有未读通知，都处理完啦 🎉' : '暂无通知'"
        :image-size="90"
      />
    </el-card>

    <div class="pager">
      <ListPagination
        :current-page="state.pageNum"
        :page-size="state.pageSize"
        :total="total"
        :disabled="batch.pending.value"
        @current-change="changePage"
        @size-change="changePageSize"
      />
    </div>

    <p v-if="unreadInPage" class="hint">点击任意通知即可标记为已读</p>
  </div>
</template>

<style scoped lang="scss">
.toolbar {
  @include flex-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 14px;

  h2 {
    font-size: 18px;
    color: $ink;
  }

  .sub {
    font-size: 12.5px;
    color: $text-muted;

    .accent {
      color: $primary;
      font-size: 14px;
    }
  }

  .right {
    display: flex;
    align-items: center;
    gap: 14px;
  }
}

.list-card {
  @include card;

  :deep(.el-card__body) {
    padding: 6px 18px;
  }
}

.items {
  display: grid;
}

.item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 8px;
  cursor: pointer;
  border-radius: $radius-sm;
  transition: background 0.15s ease;

  & + .item {
    border-top: 1px solid $border-light;
  }

  &:hover {
    background: $bg-page;
  }
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex-shrink: 0;
  background: transparent;
  border: 1px solid $border;

  &.on {
    background: $primary;
    border-color: $primary;
    box-shadow: 0 0 0 3px rgba($status-green, 0.17);
  }
}

.body {
  flex: 1;
  min-width: 0;
}

.content {
  font-size: 13.5px;
  line-height: 1.7;
  color: $text-secondary;
}

.item.unread .content {
  color: $ink;
  font-weight: 500;
}

.time {
  display: block;
  margin-top: 4px;
  font-size: 11.5px;
  color: $text-muted;
}

.tail {
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
}

.read-mark {
  font-size: 11.5px;
  color: $text-muted;
}

.from-now {
  font-size: 11.5px;
  color: $text-muted;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: center;
}

.hint {
  margin-top: 12px;
  text-align: center;
  font-size: 12px;
  color: $text-muted;
}

@media (max-width: $bp-md) {
  .toolbar .right {
    width: 100%;
    justify-content: flex-start;
    flex-wrap: wrap;
  }

  .tail .from-now {
    display: none;
  }
}
</style>
