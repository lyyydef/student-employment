<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import ListPagination from '@/components/ListPagination.vue'
import TeacherAccount from '@/components/TeacherAccount.vue'
import AdminPasswordRequests from '@/components/AdminPasswordRequests.vue'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Lock, Refresh, Search, Unlock } from '@element-plus/icons-vue'
import { adminApi } from '@/api/admin'
import { useUserStore } from '@/stores/user'
import { ROLE_LABEL } from '@/constants'
import type { RoleKey, UserVO } from '@/types/api'

/**
 * 用户管理
 *
 * 🎤 答辩可讲（防自锁，双层）：
 *   管理员封禁自己会导致**没人能再进后台**——这是治理系统里最典型也最危险的自锁。
 *   后端 `AdminService.updateUserStatus` 做了两道校验：
 *     ① `userId.equals(operatorId)` → 400「不能操作自己的账号」
 *     ② 目标角色是 ADMIN → 403「不能操作管理员账号」
 *   前端同样把这两类行的按钮禁掉并给出 tooltip 说明原因：
 *   **第一层是体验（不必点了才知道被拒），第二层才是安全（前端禁不掉的后端兜底）。**
 *
 */
const userStore = useUserStore()
const showResetRequests = ref(false)
const messageTarget = ref<UserVO | null>(null)
const messageText = ref('')
const sending = ref(false)

function composeMessage(user: UserVO) {
  messageText.value = ''
  messageTarget.value = user
}

async function sendMessage() {
  if (!messageTarget.value || !messageText.value.trim() || sending.value) return
  sending.value = true
  try {
    await adminApi.sendMessage(messageTarget.value.id, messageText.value.trim())
    ElMessage.success('私信已提交发送')
    messageTarget.value = null
  } catch {
    // 保留已输入的私信。
  } finally {
    sending.value = false
  }
}

const loading = ref(false)
const list = ref<UserVO[]>([])
const total = ref(0)
const selectedIds = ref<number[]>([])
const batchMode = ref(false)
const batchStatus = ref<0 | 1 | null>(null)
const acting = ref<number | null>(null)
const actionPending = computed(() => acting.value !== null || batchStatus.value !== null)
let listRequestId = 0
const state = reactive({
  roleKey: '' as RoleKey | '',
  keyword: '',
  pageNum: 1,
  pageSize: 10,
})

async function fetchList() {
  const requestId = ++listRequestId
  selectedIds.value = []
  loading.value = true
  try {
    const res = await adminApi.users({
      pageNum: state.pageNum,
      pageSize: state.pageSize,
      roleKey: state.roleKey || undefined,
      keyword: state.keyword.trim() || undefined,
    })
    if (requestId === listRequestId) {
      list.value = res.list
      total.value = res.total
    }
  } catch {
    if (requestId === listRequestId) {
      list.value = []
      total.value = 0
    }
  } finally {
    if (requestId === listRequestId) loading.value = false
  }
}

function search() {
  state.pageNum = 1
  fetchList()
}

function changeFilter() {
  state.pageNum = 1
  fetchList()
}

function changePage(p: number) {
  if (p === state.pageNum || actionPending.value) return
  state.pageNum = p
  fetchList()
}

function changePageSize(size: number) {
  if (size === state.pageSize || actionPending.value) return
  state.pageSize = size
  search()
}

function reset() {
  state.roleKey = ''
  state.keyword = ''
  state.pageNum = 1
  fetchList()
}

/* ── 防自锁判定（与后端两道校验一一对应）── */
const myId = computed(() => userStore.profile?.id ?? null)

/** 是否是自己 */
const isSelf = (row: UserVO) => myId.value !== null && row.id === myId.value
/** 是否管理员账号（含自己） */
const isAdminRow = (row: UserVO) => row.roleKey === 'ADMIN'
/** 是否禁止操作 */
const locked = (row: UserVO) => isSelf(row) || isAdminRow(row)
/** 锁定原因（给 tooltip） */
const lockReason = (row: UserVO) => {
  if (isSelf(row)) return '不能操作自己的账号（管理员自锁会导致无人能进后台）'
  if (isAdminRow(row)) return '不能操作管理员账号'
  return ''
}

const selectableRows = computed(() => list.value.filter((row) => !locked(row)))
const allSelected = computed(() => selectableRows.value.length > 0
  && selectedIds.value.length === selectableRows.value.length)
const selectedRows = computed(() => selectableRows.value.filter((row) => selectedIds.value.includes(row.id)))
const selectedEnabled = computed(() => selectedRows.value.filter((row) => row.status === 1))
const selectedBanned = computed(() => selectedRows.value.filter((row) => row.status === 0))

function toggleBatchMode() {
  batchMode.value = !batchMode.value
  selectedIds.value = []
}

function selectPage(status?: 0 | 1) {
  selectedIds.value = selectableRows.value
    .filter((row) => status === undefined || row.status === status)
    .map((row) => row.id)
}

function toggleSelected(row: UserVO, checked: boolean) {
  if (locked(row)) return
  selectedIds.value = checked
    ? [...new Set([...selectedIds.value, row.id])]
    : selectedIds.value.filter((id) => id !== row.id)
}

async function updateBatchStatus(status: 0 | 1) {
  if (loading.value || actionPending.value) return
  const rows = status === 0 ? selectedEnabled.value : selectedBanned.value
  if (!rows.length) return
  const userIds = rows.map((row) => row.id)
  const action = status === 0 ? '封禁' : '解封'
  batchStatus.value = status
  try {
    await ElMessageBox.confirm(
      `确定${action}当前页选中的 ${userIds.length} 个账号吗？${status === 0 ? '封禁后这些账号将无法登录。' : '解封后这些账号可正常登录。'}`,
      `批量${action}`,
      {
        type: status === 0 ? 'warning' : 'info',
        confirmButtonText: `确认批量${action}`,
        cancelButtonText: '取消',
        center: true,
        customClass: 'admin-message-box',
      },
    )
    const changed = await adminApi.setUserStatuses(userIds, status)
    ElMessage.success(`已${action} ${changed} 个账号`)
    await fetchList()
  } catch {
    /* 取消时保留勾选，接口失败由请求层提示。 */
  } finally {
    batchStatus.value = null
  }
}

async function toggleStatus(row: UserVO) {
  if (locked(row) || actionPending.value || loading.value) return
  const ban = row.status === 1
  const action = ban ? '封禁' : '解封'
  acting.value = row.id
  try {
    await ElMessageBox.confirm(
      ban
        ? `确定封禁用户「${row.username}」吗？封禁后该账号将无法登录平台。`
        : `确定解封用户「${row.username}」吗？解封后该账号可正常登录。`,
      `${action}用户`,
      {
        type: 'warning',
        confirmButtonText: `确认${action}`,
        cancelButtonText: '取消',
        center: true,
        customClass: 'admin-message-box',
      },
    )
    await adminApi.setUserStatus(row.id, ban ? 0 : 1)
    ElMessage.success(
      ban ? `已封禁「${row.username}」，该账号将无法登录` : `已解封「${row.username}」`,
    )
    await fetchList()
  } catch {
    /* request 层已提示（含后端 400/403 兜底） */
  } finally {
    acting.value = null
  }
}

const roleOptions = (Object.keys(ROLE_LABEL) as RoleKey[]).map((k) => ({
  value: k,
  label: ROLE_LABEL[k],
}))

const asUser = (row: unknown) => row as UserVO

onMounted(fetchList)
</script>

<template>
  <div class="user-page">
    <AdminPasswordRequests v-model="showResetRequests" />
    <el-dialog :model-value="!!messageTarget" :title="'发私信给 ' + (messageTarget?.username ?? '')"
               width="min(480px, calc(100% - 24px))" append-to-body
               :show-close="!sending" :close-on-click-modal="!sending" :close-on-press-escape="!sending"
               @update:model-value="!$event && (messageTarget = null)">
      <el-input v-model="messageText" type="textarea" :rows="5" maxlength="500" show-word-limit
                aria-label="私信内容" placeholder="输入发送到对方通知中心的私信" />
      <template #footer>
        <el-button :disabled="sending" @click="messageTarget = null">取消</el-button>
        <el-button type="primary" :loading="sending" :disabled="!messageText.trim()" @click="sendMessage">发送私信</el-button>
      </template>
    </el-dialog>
    <div class="toolbar">
      <div class="left">
        <h2>用户管理</h2>
        <span class="sub">
          共 {{ total }} 个账号 · 封禁后该账号无法登录
        </span>
      </div>
      <div class="right">
        <el-input
          v-model="state.keyword"
          placeholder="搜索用户名或企业名称"
          clearable
          class="w180"
          :disabled="actionPending"
          :prefix-icon="Search"
          @keyup.enter="search"
          @clear="search"
        />
        <el-select v-model="state.roleKey" placeholder="全部角色" clearable class="w130" :disabled="actionPending" @change="changeFilter">
          <el-option v-for="o in roleOptions" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <el-button :icon="Refresh" :disabled="actionPending" @click="search">查询</el-button>
        <el-button v-if="state.keyword || state.roleKey" :disabled="actionPending" @click="reset">重置</el-button>
        <TeacherAccount @created="search" />
        <el-button @click="showResetRequests = true">密码重置申请</el-button>
        <el-button :type="batchMode ? 'default' : 'primary'" :disabled="actionPending" @click="toggleBatchMode">
          {{ batchMode ? '退出批量编辑' : '批量编辑' }}
        </el-button>
      </div>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      class="mb16"
      title="当前账号和管理员账号受保护"
    />

    <div v-if="batchMode" class="batch-tools" role="group" aria-label="当前页批量操作">
      <div class="batch-select">
        <span class="selection-count" aria-live="polite">当前页已选 {{ selectedIds.length }} 个</span>
        <el-button size="small" :disabled="loading || actionPending || !selectableRows.length" @click="selectPage()">
          全选本页
        </el-button>
        <el-button size="small" :disabled="loading || actionPending" @click="selectPage(1)">选中正常</el-button>
        <el-button size="small" :disabled="loading || actionPending" @click="selectPage(0)">选中已封禁</el-button>
        <el-button size="small" link :disabled="actionPending || !selectedIds.length" @click="selectedIds = []">
          清空选择
        </el-button>
      </div>
      <div class="batch-actions">
        <el-button
          size="small" type="danger" plain :icon="Lock"
          :disabled="loading || actionPending || !selectedEnabled.length" :loading="batchStatus === 0"
          @click="updateBatchStatus(0)"
        >
          批量封禁（{{ selectedEnabled.length }}）
        </el-button>
        <el-button
          size="small" type="success" plain :icon="Unlock"
          :disabled="loading || actionPending || !selectedBanned.length" :loading="batchStatus === 1"
          @click="updateBatchStatus(1)"
        >
          批量解封（{{ selectedBanned.length }}）
        </el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="list" row-key="id" class="table">
      <el-table-column v-if="batchMode" width="52" align="center">
        <template #header>
          <el-checkbox
            aria-label="全选当前页可操作账号"
            :model-value="allSelected"
            :indeterminate="selectedIds.length > 0 && !allSelected"
            :disabled="loading || actionPending || !selectableRows.length"
            @change="(checked: boolean | string | number) => checked ? selectPage() : selectedIds = []"
          />
        </template>
        <template #default="{ row }">
          <el-checkbox
            :aria-label="'选择 ' + row.username"
            :model-value="selectedIds.includes(row.id)"
            :disabled="loading || actionPending || locked(asUser(row))"
            @change="(checked: boolean | string | number) => toggleSelected(asUser(row), checked === true)"
          />
        </template>
      </el-table-column>
      <el-table-column label="用户" min-width="180">
        <template #default="{ row }">
          <div class="user-cell">
            <div class="avatar" :class="{ admin: row.roleKey === 'ADMIN' }">
              {{ (row.username || '?').charAt(0).toUpperCase() }}
            </div>
            <div class="uc-body">
              <b>{{ row.username }}</b>
              <span v-if="row.companyName" class="muted">{{ row.companyName }}</span>
              <span v-if="isSelf(asUser(row))" class="self-tag">（当前登录）</span>
            </div>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="角色" width="120">
        <template #default="{ row }">
          <el-tag
            size="small"
            effect="plain"
            :type="row.roleKey === 'ADMIN' ? 'warning' : row.roleKey === 'COMPANY' ? 'success' : 'primary'"
          >
            {{ ROLE_LABEL[row.roleKey as RoleKey] ?? row.roleKey }}
          </el-tag>
        </template>
      </el-table-column>

      <el-table-column label="账号状态" width="120">
        <template #default="{ row }">
          <el-tag size="small" :type="row.status === 1 ? 'success' : 'danger'" effect="dark">
            {{ row.status === 1 ? '正常' : '已封禁' }}
          </el-tag>
        </template>
      </el-table-column>

      <el-table-column label="用户 ID" width="100">
        <template #default="{ row }">
          <span class="muted">#{{ row.id }}</span>
        </template>
      </el-table-column>

      <el-table-column label="操作" width="205" fixed="right">
        <template #default="{ row }">
          <el-button size="small" link type="primary" @click="composeMessage(asUser(row))">发私信</el-button>
          <el-tooltip v-if="locked(asUser(row))" :content="lockReason(asUser(row))" placement="top">
            <span>
              <el-button size="small" :icon="Lock" disabled>
                {{ isSelf(asUser(row)) ? '当前账号' : '受保护' }}
              </el-button>
            </span>
          </el-tooltip>

          <el-button
            v-else-if="row.status === 1"
            size="small"
            type="danger"
            plain
            :icon="Lock"
            :loading="acting === row.id"
            :disabled="actionPending"
            @click="toggleStatus(asUser(row))"
          >
            封禁
          </el-button>

          <el-button
            v-else
            size="small"
            type="success"
            plain
            :icon="Unlock"
            :loading="acting === row.id"
            :disabled="actionPending"
            @click="toggleStatus(asUser(row))"
          >
            解封
          </el-button>
        </template>
      </el-table-column>

      <template #empty>
        <el-empty description="没有匹配的用户" :image-size="90" />
      </template>
    </el-table>

    <div class="pager">
      <ListPagination
        :current-page="state.pageNum"
        :page-size="state.pageSize"
        :total="total"
        :disabled="actionPending"
        @current-change="changePage"
        @size-change="changePageSize"
      />
    </div>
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
  }

  .right {
    display: flex;
    gap: 10px;
    flex-wrap: wrap;
  }
}

.w180 {
  width: 180px;
}
.w130 {
  width: 130px;
}

.mb16 {
  margin-bottom: 16px;
}

.batch-tools,
.batch-select,
.batch-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.batch-tools {
  justify-content: space-between;
  border: 1px solid $border-light;
  background: #fff;
  border-radius: $radius-sm;
  padding: 10px 12px;
  margin-bottom: 12px;

  :deep(.el-button + .el-button) {
    margin-left: 0;
  }
}

.selection-count {
  color: $text-secondary;
  font-size: 12.5px;
}

.table {
  @include card;
  overflow: hidden;

  :deep(.el-table__header th) {
    background: $bg-page;
    color: $text-secondary;
    font-weight: 600;
  }
}

.user-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.avatar {
  width: 30px;
  height: 30px;
  flex-shrink: 0;
  border-radius: 50%;
  display: grid;
  place-items: center;
  font-size: 13px;
  font-weight: 700;
  color: #fff;
  background: $dark-gradient;

  &.admin {
    background: $accent;
  }
}

.uc-body {
  display: flex;
  align-items: baseline;
  gap: 6px;
  min-width: 0;

  b {
    font-size: 13.5px;
    color: $ink;
  }
}

.self-tag {
  font-size: 11.5px;
  color: $accent;
}

.muted {
  font-size: 12.5px;
  color: $text-muted;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: center;

  :deep(.el-pagination) {
    flex-wrap: wrap;
    justify-content: center;
    row-gap: 8px;
  }
}
</style>
