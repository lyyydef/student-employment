<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { adminApi, type IssuedReset, type ResetRequest, type ResetRequestStatus } from '@/api/admin'
import ListPagination from '@/components/ListPagination.vue'

const open = defineModel<boolean>({ required: true })
const page = ref(1)
const size = ref(10)
const total = ref(0)
const status = ref<ResetRequestStatus | ''>('PENDING')
const list = ref<ResetRequest[]>([])
const loading = ref(false)
const selected = ref<ResetRequest | null>(null)
const approved = ref(true)
const note = ref('')
const currentPassword = ref('')
const issued = ref<IssuedReset | null>(null)
const saving = ref(false)
const labels: Record<ResetRequestStatus, string> = { PENDING: '待处理', APPROVED: '已授权', REJECTED: '已驳回', USED: '已重置' }

async function load() {
  loading.value = true
  try {
    const res = await adminApi.passwordResetRequests({ pageNum: page.value, pageSize: size.value, status: status.value || undefined })
    list.value = res.list
    total.value = res.total
  } catch {
    // 保留已加载的申请。
  } finally {
    loading.value = false
  }
}

watch(open, (visible) => {
  if (visible) {
    page.value = 1
    void load()
  } else {
    selected.value = null
    issued.value = null
    currentPassword.value = ''
  }
})

function decide(row: ResetRequest, allow: boolean) {
  selected.value = row
  approved.value = allow
  note.value = ''
  currentPassword.value = ''
}

async function submit() {
  if (!selected.value || !note.value.trim() || saving.value) return
  saving.value = true
  try {
    issued.value = await adminApi.decidePasswordReset(selected.value.id, {
      approved: approved.value, note: note.value.trim(), currentPassword: currentPassword.value,
    })
    selected.value = null
    ElMessage.success(approved.value ? '已授权并发送通知' : '已驳回申请')
    await load()
  } catch {
    // 请求层会呈现后端提示。
  } finally {
    currentPassword.value = ''
    saving.value = false
  }
}

async function copyCode() {
  if (!issued.value) return
  try {
    await navigator.clipboard.writeText(issued.value.resetCode)
    ElMessage.success('已复制重置码')
  } catch {
    ElMessage.info('请选择输入框中的重置码后复制')
  }
}
</script>

<template>
  <el-dialog v-model="open" title="密码重置申请" width="min(780px, calc(100% - 24px))" append-to-body
             :show-close="!saving" :close-on-click-modal="!saving" :close-on-press-escape="!saving">
    <div v-if="issued" class="reset-panel">
      <p>已向 {{ issued.username }} 发送重置通知。账号已退出时，请通过核实过的联系方式转交下方重置码。</p>
      <p>一次性重置码，有效 {{ issued.validMinutes }} 分钟</p>
      <el-input :model-value="issued.resetCode" readonly aria-label="一次性重置码" />
      <div><el-button @click="copyCode">复制重置码</el-button><el-button type="primary" @click="issued = null">关闭凭证</el-button></div>
    </div>
    <form v-else-if="selected" class="reset-panel" @submit.prevent="submit">
      <p>{{ approved ? '核实申请人的身份后，为该账号授权设置新密码。' : '确认本次申请无法通过后填写处理说明。' }}</p>
      <b>{{ selected.username }}</b>
      <el-input v-model="note" type="textarea" maxlength="200" show-word-limit required
                :placeholder="approved ? '填写身份核实记录' : '填写驳回原因'" aria-label="处理说明" />
      <el-input v-model="currentPassword" type="password" autocomplete="current-password" required
                placeholder="输入当前管理员密码" aria-label="当前管理员密码" />
      <div>
        <el-button :disabled="saving" @click="selected = null">返回申请列表</el-button>
        <el-button type="primary" native-type="submit" :loading="saving" :disabled="!note.trim() || !currentPassword">
          {{ approved ? '确认授权' : '确认驳回' }}
        </el-button>
      </div>
    </form>
    <template v-else>
      <el-select v-model="status" aria-label="申请状态" style="width: 145px" @change="page = 1; load()">
        <el-option label="全部" value="" />
        <el-option v-for="(label, key) of labels" :key="key" :label="label" :value="key" />
      </el-select>
      <el-table v-loading="loading" :data="list" row-key="id" empty-text="暂无重置申请">
        <el-table-column label="用户名" prop="username" min-width="120" />
        <el-table-column label="申请时间" prop="requestedAt" min-width="165" />
        <el-table-column label="状态" width="85">
          <template #default="{ row }">{{ labels[row.status as ResetRequestStatus] }}</template>
        </el-table-column>
        <el-table-column label="处理说明" prop="handlingNote" min-width="100" show-overflow-tooltip />
        <el-table-column label="操作" width="145">
          <template #default="{ row }">
            <template v-if="row.status === 'PENDING'">
              <el-button link type="primary" @click="decide(row as ResetRequest, true)">授权重置</el-button>
              <el-button link type="danger" @click="decide(row as ResetRequest, false)">驳回</el-button>
            </template>
          </template>
        </el-table-column>
      </el-table>
      <ListPagination :current-page="page" :page-size="size" :total="total" :disabled="loading"
                      @current-change="page = $event; load()" @size-change="size = $event; page = 1; load()" />
    </template>
  </el-dialog>
</template>

<style scoped>
.reset-panel { display: grid; gap: 12px; }
.reset-panel p { margin: 0; line-height: 1.6; }
</style>
