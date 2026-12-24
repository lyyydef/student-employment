<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import ListPagination from '@/components/ListPagination.vue'
import ListBatchBar from '@/components/ListBatchBar.vue'
import { useListBatch } from '@/composables/useListBatch'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Check, Close, Refresh, View } from '@element-plus/icons-vue'
import StatusTag from '@/components/StatusTag.vue'
import { adminApi } from '@/api/admin'
import type { JobVO } from '@/api/job'
import { formatDate, formatSalary } from '@/utils/format'
import type { AuditStatus } from '@/types/api'

/**
 * 职位审核
 *
 * 🎤 答辩可讲：与「企业审核」同构，但多了一层**内容预览**——
 *   职位审核要看的是 JD 本身（描述是否规范、要求是否合理），
 *   所以预览弹窗把企业端填的原文完整呈现，审核员不必来回切页面。
 *   审核通过后职位立即出现在门户/学生端职位大厅（`pageApproved` 只放行 APPROVED），
 *   这是"审核放行动线"的关键一环。
 *
 * ⚠️ 同样只有 PENDING 可决策；驳回必填理由（理由会透给企业端职位管理的 tooltip）。
 */
const loading = ref(false)
const list = ref<JobVO[]>([])
const total = ref(0)
const state = reactive({
  auditStatus: 'PENDING' as AuditStatus | '',
  pageNum: 1,
  pageSize: 10,
})

const counts = reactive({ PENDING: 0, APPROVED: 0, REJECTED: 0, CLOSED: 0, ALL: 0 })

async function fetchList() {
  loading.value = true
  try {
    const res = await adminApi.jobs({
      pageNum: state.pageNum,
      pageSize: state.pageSize,
      auditStatus: state.auditStatus || undefined,
    })
    list.value = res.list
    total.value = res.total
  } catch {
    list.value = []
    total.value = 0
  } finally {
    loading.value = false
  }
}

async function fetchCounts() {
  const statuses = ['PENDING', 'APPROVED', 'REJECTED', 'CLOSED'] as const
  try {
    const [all, ...filtered] = await Promise.all([
      adminApi.jobs({ pageSize: 1 }),
      ...statuses.map((auditStatus) => adminApi.jobs({ pageSize: 1, auditStatus })),
    ])
    counts.ALL = all.total
    statuses.forEach((status, index) => { counts[status] = filtered[index].total })
  } catch {
    /* 保留上次统计。 */
  }
}

const tabs = computed(() => [
  { value: '' as const, label: '全部', count: counts.ALL },
  { value: 'PENDING' as const, label: '待审核', count: counts.PENDING },
  { value: 'APPROVED' as const, label: '已通过', count: counts.APPROVED },
  { value: 'REJECTED' as const, label: '已驳回', count: counts.REJECTED },
  { value: 'CLOSED' as const, label: '已下线', count: counts.CLOSED },
])

function changeFilter(v: AuditStatus | '') {
  state.auditStatus = v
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

async function refreshAll() {
  await Promise.all([fetchList(), fetchCounts()])
}

const acting = ref<number | null>(null)

async function approve(row: JobVO) {
  acting.value = row.id
  try {
    await adminApi.auditJob(row.id, { approved: true })
    ElMessage.success(`《${row.title}》已通过审核，现在学生端可见了`)
    await refreshAll()
  } catch {
    /* request 层已提示 */
  } finally {
    acting.value = null
  }
}

/* ── 驳回（理由必填）── */
const rejectVisible = ref(false)
const rejectRow = ref<JobVO | null>(null)
const rejectReason = ref('')
const rejectSaving = ref(false)

const REASON_PRESETS = [
  '职位描述过于简单，缺少具体岗位职责',
  '任职要求与实际岗位不符',
  '薪资范围填写不规范',
  '职位信息涉嫌虚假招聘',
]

function openReject(row: JobVO) {
  rejectRow.value = row
  rejectReason.value = ''
  rejectVisible.value = true
}

async function submitReject() {
  const reason = rejectReason.value.trim()
  if (!reason) {
    ElMessage.warning('请填写驳回理由，企业需要据此修改职位')
    return
  }
  if (!rejectRow.value) return
  rejectSaving.value = true
  try {
    await adminApi.auditJob(rejectRow.value.id, { approved: false, reason })
    ElMessage.success('已驳回，企业端职位管理可见驳回理由并可修改后重提')
    rejectVisible.value = false
    await refreshAll()
  } catch {
    /* request 层已提示 */
  } finally {
    rejectSaving.value = false
  }
}

/* ── 预览 ── */
const preview = ref<JobVO | null>(null)
/** el-table 插槽 row 的宽松类型收窄（一处定义，模板复用） */
const asJob = (row: unknown) => row as JobVO

/** 从预览弹窗决策：先取快照再关闭 */
function approveFromPreview() {
  const row = preview.value
  preview.value = null
  if (row) approve(row)
}

function rejectFromPreview() {
  const row = preview.value
  preview.value = null
  if (row) openReject(row)
}

async function offline(row: JobVO) {
  let reason = ''
  try {
    const res = await ElMessageBox.prompt(
      `下线后学生端将看不到《${row.title}》，已投递的流程不受影响。`,
      '下线职位',
      {
        inputPlaceholder: '请填写下线理由，企业会收到通知',
        inputValidator: (v) => !!v?.trim() || '请填写下线理由',
        confirmButtonText: '下线',
        cancelButtonText: '取消',
        type: 'warning',
      },
    )
    reason = res.value.trim()
  } catch {
    return
  }
  acting.value = row.id
  try {
    await adminApi.offlineJob(row.id, reason)
    ElMessage.success('已下线，企业会收到通知')
    await refreshAll()
  } catch {
    /* request 层已提示 */
  } finally {
    acting.value = null
  }
}

const batch = useListBatch(list, [
  { label: '通过', selectLabel: '待审核', type: 'success', eligible: (row) => row.auditStatus === 'PENDING',
    apply: (row) => adminApi.auditJob(row.id, { approved: true }, true) },
  { label: '驳回', selectLabel: '待审核', type: 'danger', reasonLimit: 200, eligible: (row) => row.auditStatus === 'PENDING',
    apply: (row, reason) => adminApi.auditJob(row.id, { approved: false, reason }, true) },
  { label: '下线', selectLabel: '招聘中', type: 'danger', reasonLimit: 200, eligible: (row) => row.auditStatus === 'APPROVED',
    description: '下线后学生端将看不到这些职位。', apply: (row, reason) => adminApi.offlineJob(row.id, reason, true) },
], refreshAll)

onMounted(refreshAll)
</script>

<template>
  <div class="audit-page">
    <div class="toolbar">
      <div class="left">
        <h2>职位审核</h2>
        <span class="sub">通过后职位立即出现在学生端职位大厅 · 驳回必须填写理由</span>
      </div>
      <el-button :icon="Refresh" @click="refreshAll">刷新</el-button>
    </div>

    <div class="filters">
      <el-radio-group :model-value="state.auditStatus" @change="changeFilter($event as never)">
        <el-radio-button v-for="t in tabs" :key="t.label" :value="t.value">
          {{ t.label }}<span class="badge">{{ t.count }}</span>
        </el-radio-button>
      </el-radio-group>
    </div>

    <ListBatchBar :batch="batch" :disabled="loading || acting !== null || rejectSaving || rejectVisible || preview !== null" />
    <el-table v-loading="loading || batch.pending.value" :ref="batch.table" @selection-change="batch.updateSelection" :data="list" row-key="id" class="table" :fit="true">
      <el-table-column v-if="batch.active.value" type="selection" width="48" :selectable="batch.selectable" />
      <el-table-column prop="title" label="职位名称" min-width="170">
        <template #default="{ row }">
          <span class="title-cell">{{ row.title }}</span>
        </template>
      </el-table-column>

      <el-table-column prop="companyName" label="企业" min-width="150" show-overflow-tooltip />

      <el-table-column label="薪资" width="105">
        <template #default="{ row }">
          <span class="salary">{{ formatSalary(row.salary) }}</span>
        </template>
      </el-table-column>

      <el-table-column label="专业要求" width="140">
        <template #default="{ row }">{{ row.major || '不限' }}</template>
      </el-table-column>

      <el-table-column label="审核状态" width="150">
        <template #default="{ row }">
          <div class="status-cell">
            <StatusTag :status="row.auditStatus" />
            <el-tooltip v-if="row.rejectReason" :content="row.rejectReason" placement="top">
              <span class="reason">驳回理由</span>
            </el-tooltip>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="提交时间" width="110">
        <template #default="{ row }">{{ formatDate(row.updateTime) }}</template>
      </el-table-column>

      <el-table-column label="操作" width="230" fixed="right" class-name="action-col">
        <template #default="{ row }">
          <div class="action-btns">
            <el-button link type="primary" :icon="View" @click="preview = asJob(row)">预览</el-button>
            <el-button
              v-if="row.auditStatus === 'APPROVED'"
              link
              type="warning"
              :loading="acting === row.id"
              @click="offline(asJob(row))"
            >
              下线
            </el-button>
            <template v-if="row.auditStatus === 'PENDING'">
              <el-button
                link
                type="success"
                :icon="Check"
                :loading="acting === row.id"
                @click="approve(asJob(row))"
              >
                通过
              </el-button>
              <el-button link type="danger" :icon="Close" @click="openReject(asJob(row))">驳回</el-button>
            </template>
          </div>
        </template>
      </el-table-column>

      <template #empty>
        <el-empty
          :description="state.auditStatus === 'PENDING' ? '没有待审核的职位 🎉' : '暂无数据'"
          :image-size="90"
        />
      </template>
    </el-table>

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

    <!-- ══════ 预览（审核员看原文）══════ -->
    <el-dialog
      :model-value="preview !== null"
      :title="preview?.title"
      width="680px"
      align-center
      @update:model-value="preview = null"
      @closed="preview = null"
    >
      <template v-if="preview">
        <div class="pv-meta">
          <span class="salary">{{ formatSalary(preview.salary) }}</span>
          <span>🏢 {{ preview.companyName }}</span>
          <span>📘 {{ preview.major || '专业不限' }}</span>
          <StatusTag :status="preview.auditStatus" />
        </div>

        <JobFacts :job="preview" />
        <h4>职位描述</h4>
        <p class="text">{{ preview.description || '（企业未填写）' }}</p>

        <h4>任职要求</h4>
        <p class="text">{{ preview.requirement || '（企业未填写）' }}</p>

        <el-alert
          v-if="preview.rejectReason"
          type="error"
          :closable="false"
          show-icon
          class="mt12"
          :title="`上次驳回理由：${preview.rejectReason}`"
        />
      </template>

      <template #footer>
        <el-button @click="preview = null">关闭</el-button>
        <template v-if="preview?.auditStatus === 'PENDING'">
          <el-button type="danger" plain @click="rejectFromPreview">驳回</el-button>
          <el-button type="success" @click="approveFromPreview">通过</el-button>
        </template>
      </template>
    </el-dialog>

    <!-- ══════ 驳回 ══════ -->
    <el-dialog v-model="rejectVisible" title="驳回职位" width="520px" align-center>
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        class="mb16"
        title="驳回理由会展示给企业（职位管理页可见），请写清具体问题"
      />

      <p class="dlg-company">职位：<b>{{ rejectRow?.title }}</b> · {{ rejectRow?.companyName }}</p>

      <div class="presets">
        <span class="preset-label">常用理由：</span>
        <el-tag
          v-for="r in REASON_PRESETS"
          :key="r"
          class="preset"
          effect="plain"
          size="small"
          @click="rejectReason = r"
        >
          {{ r }}
        </el-tag>
      </div>

      <el-input
        v-model="rejectReason"
        type="textarea"
        :rows="3"
        maxlength="255"
        show-word-limit
        placeholder="请填写驳回理由（必填）"
        class="mt12"
      />

      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="rejectSaving" @click="submitReject">确认驳回</el-button>
      </template>
    </el-dialog>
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
}

.filters {
  margin-bottom: 14px;
}

.badge {
  margin-left: 4px;
  font-size: 11px;
  opacity: 0.7;
  font-variant-numeric: tabular-nums;
}

.table {
  @include card;
  overflow: hidden;

  :deep(.el-table) {
    width: 100% !important;

    /* 固定列阴影效果 */
    .el-fixed-column--right,
    th.el-table-fixed-column--right,
    td.el-table-fixed-column--right {
      position: sticky !important;
      right: 0 !important;
      box-shadow: -4px 0 8px rgba(0, 0, 0, 0.06);
      background: #fff;
      z-index: 2;
    }

    /* 表头固定列 */
    thead th.el-table-fixed-column--right {
      z-index: 3;
    }
  }

  :deep(.el-table__header th) {
    background: $bg-page;
    color: $text-secondary;
    font-weight: 600;
  }

  /* 防止横向滚动 */
  :deep(.el-table__body-wrapper) {
    overflow-x: hidden !important;
  }
}

.title-cell {
  font-weight: 500;
  color: $ink;
}

.salary {
  color: $accent;
  font-weight: 600;
}

.status-cell {
  display: flex;
  align-items: center;
  gap: 6px;
}

.reason {
  font-size: 11.5px;
  color: $status-red;
  cursor: help;
  border-bottom: 1px dashed currentColor;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: center;
}

/* 预览 */
.pv-meta {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 14px;
  font-size: 13px;
  color: $text-secondary;
}

h4 {
  margin: 14px 0 8px;
  font-size: 14px;
  color: $ink;
}

.text {
  white-space: pre-wrap;
  line-height: 1.9;
  color: $text-secondary;
  font-size: 13.5px;
}

.mt12 {
  margin-top: 14px;
}

.mb16 {
  margin-bottom: 16px;
}

.dlg-company {
  font-size: 13.5px;
  color: $text-secondary;
  margin-bottom: 12px;

  b {
    color: $ink;
  }
}

.presets {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.preset-label {
  font-size: 12px;
  color: $text-muted;
}

.preset {
  cursor: pointer;

  &:hover {
    border-color: $primary;
    color: $primary;
  }
}

/* 操作按钮优化 */
.action-btns {
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: 2px;
  white-space: nowrap;

  .el-button {
    padding: 4px 6px !important;
    font-size: 13px;
    margin-left: 0 !important;

    &.is-link {
      font-weight: 500;
    }
  }
}

:deep(.action-col) {
  .cell {
    overflow: visible !important;
    padding: 8px 12px !important;
  }
}
</style>
