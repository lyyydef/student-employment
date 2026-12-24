<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import ListPagination from '@/components/ListPagination.vue'
import ListBatchBar from '@/components/ListBatchBar.vue'
import { useListBatch } from '@/composables/useListBatch'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Check, Close, Refresh, View } from '@element-plus/icons-vue'
import StatusTag from '@/components/StatusTag.vue'
import CompanyLicensePreview from '@/components/CompanyLicensePreview.vue'
import { adminApi } from '@/api/admin'
import type { CompanyVO } from '@/api/company'
import { formatDate } from '@/utils/format'
import type { AuditStatus } from '@/types/api'

/**
 * 企业资质审核
 *
 * 🎤 答辩可讲：**驳回理由必填**——驳回不是闭环终点，而是闭环起点。
 *   企业要拿着这条理由去改资料再重提（工作台的「修改资料并重提审核」），
 *   理由写得含糊（"资质不符"）企业就无从下手，重提还是会被驳回。
 *   所以前端把它做成必填，后端 `AdminService.auditCompany` 也有同样校验
 *   （"驳回企业必须填写理由"），双层把关。
 *
 * ⚠️ 状态门控：只有 PENDING 的企业能决策（后端非 PENDING 会返回 1004）。
 *    已通过/已驳回的行不显示操作按钮——把后端守卫画出来，而不是画个必然报错的按钮。
 */
const loading = ref(false)
const list = ref<CompanyVO[]>([])
const total = ref(0)
const state = reactive({
  auditStatus: 'PENDING' as AuditStatus | '',
  keyword: '',
  pageNum: 1,
  pageSize: 10,
})

/** 各状态条数（Tab 角标，默认落在"待审核"上） */
const counts = reactive({ PENDING: 0, APPROVED: 0, REJECTED: 0, ALL: 0 })

async function fetchList() {
  loading.value = true
  try {
    const res = await adminApi.companies({
      pageNum: state.pageNum,
      pageSize: state.pageSize,
      auditStatus: state.auditStatus || undefined,
      keyword: state.keyword.trim() || undefined,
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
  const statuses = ['PENDING', 'APPROVED', 'REJECTED'] as const
  try {
    const [all, ...filtered] = await Promise.all([
      adminApi.companies({ pageSize: 1 }),
      ...statuses.map((auditStatus) => adminApi.companies({ pageSize: 1, auditStatus })),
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
])

function changeFilter(v: AuditStatus | '') {
  state.auditStatus = v
  state.pageNum = 1
  fetchList()
}

function searchCompanies() {
  state.pageNum = 1
  state.auditStatus = ''
  void fetchList()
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

/* ── 通过 ── */
const acting = ref<number | null>(null)

async function approve(row: CompanyVO) {
  acting.value = row.id
  try {
    await adminApi.auditCompany(row.id, { approved: true })
    ElMessage.success(`已通过《${row.companyName}》的资质审核，企业现在可以发布职位了`)
    await refreshAll()
  } catch {
    /* request 层已提示 */
  } finally {
    acting.value = null
  }
}

/* ── 驳回（理由必填）── */
const rejectVisible = ref(false)
const rejectRow = ref<CompanyVO | null>(null)
const rejectReason = ref('')
const rejectSaving = ref(false)

/** 常用驳回理由（一键填入，减少手打） */
const REASON_PRESETS = [
  '营业执照信息与企业名称不一致',
  '营业执照已过期或图片不清晰',
  '企业名称与实际经营主体不符',
  '未提供有效的营业执照附件',
]

function openReject(row: CompanyVO) {
  rejectRow.value = row
  rejectReason.value = ''
  rejectVisible.value = true
}

async function submitReject() {
  const reason = rejectReason.value.trim()
  if (!reason) {
    ElMessage.warning('请填写驳回理由，企业需要据此修改资料')
    return
  }
  if (!rejectRow.value) return
  rejectSaving.value = true
  try {
    await adminApi.auditCompany(rejectRow.value.id, { approved: false, reason })
    ElMessage.success('已驳回，企业将收到通知并可修改资料后重提')
    rejectVisible.value = false
    await refreshAll()
  } catch {
    /* request 层已提示 */
  } finally {
    rejectSaving.value = false
  }
}

/* ── 详情 / 执照预览 ── */
const detail = ref<CompanyVO | null>(null)

/** 详情弹窗里的"通过"：先取快照再关弹窗（避免读到已置空的 detail） */
function approveFromDetail() {
  const row = detail.value
  detail.value = null
  if (row) approve(row)
}

function rejectFromDetail() {
  const row = detail.value
  detail.value = null
  if (row) openReject(row)
}

const asCompany = (row: unknown) => row as CompanyVO

const batch = useListBatch(list, [
  { label: '通过', selectLabel: '待审核', type: 'success', eligible: (row) => row.auditStatus === 'PENDING',
    apply: (row) => adminApi.auditCompany(row.id, { approved: true }, true) },
  { label: '驳回', selectLabel: '待审核', type: 'danger', reasonLimit: 200, eligible: (row) => row.auditStatus === 'PENDING',
    apply: (row, reason) => adminApi.auditCompany(row.id, { approved: false, reason }, true) },
], refreshAll)

onMounted(refreshAll)
</script>

<template>
  <div class="audit-page">
    <div class="toolbar">
      <div class="left">
        <h2>企业资质审核</h2>
        <span class="sub">通过后企业才能发布职位 · 驳回必须填写理由</span>
      </div>
      <el-button :icon="Refresh" @click="refreshAll">刷新</el-button>
    </div>

    <div class="filters">
      <el-input v-model="state.keyword" aria-label="搜索企业名称或账号" placeholder="搜索企业名称或账号"
                clearable style="width: min(250px, 100%); margin-right: 8px" @keyup.enter="searchCompanies"
                @clear="searchCompanies" />
      <el-button type="primary" plain @click="searchCompanies">查询企业</el-button>
      <el-radio-group :model-value="state.auditStatus" @change="changeFilter($event as never)">
        <el-radio-button v-for="t in tabs" :key="t.label" :value="t.value">
          {{ t.label }}<span class="badge">{{ t.count }}</span>
        </el-radio-button>
      </el-radio-group>
    </div>

    <ListBatchBar :batch="batch" :disabled="loading || acting !== null || rejectSaving || rejectVisible || detail !== null" />
    <el-table v-loading="loading || batch.pending.value" :ref="batch.table" @selection-change="batch.updateSelection" :data="list" row-key="id" class="table" :fit="true">
      <el-table-column v-if="batch.active.value" type="selection" width="48" :selectable="batch.selectable" />
      <el-table-column label="企业" min-width="200">
        <template #default="{ row }">
          <div class="company-cell">
            <div class="avatar">{{ (row.companyName || '企').charAt(0) }}</div>
            <div class="cc-body">
              <b>{{ row.companyName }}</b>
              <span class="muted">账号：{{ row.username || '-' }}</span>
            </div>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="营业执照" width="120">
        <template #default="{ row }">
          <CompanyLicensePreview v-if="row.licenseUrl" :company-id="row.id" />
          <el-tag v-else size="small" type="warning" effect="plain">未上传</el-tag>
        </template>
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

      <el-table-column label="操作" width="190" fixed="right" class-name="action-col">
        <template #default="{ row }">
          <div class="action-btns">
            <el-button size="small" type="primary" :icon="View" @click="detail = asCompany(row)">详情</el-button>
            <!-- 只有待审核才能决策：把后端守卫（非 PENDING 返回 1004）画出来 -->
            <template v-if="row.auditStatus === 'PENDING'">
              <el-button
                type="success"
                :icon="Check"
                size="small"
                :loading="acting === row.id"
                @click="approve(asCompany(row))"
              >
                通过
              </el-button>
              <el-button size="small" type="danger" :icon="Close" @click="openReject(asCompany(row))">驳回</el-button>
            </template>
          </div>
        </template>
      </el-table-column>

      <template #empty>
        <el-empty
          :description="state.auditStatus === 'PENDING' ? '没有待审核的企业 🎉' : '暂无数据'"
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

    <!-- ══════ 驳回（理由必填）══════ -->
    <el-dialog v-model="rejectVisible" title="驳回企业资质" width="520px" align-center>
      <el-alert
        type="warning"
        :closable="false"
        show-icon
        class="mb16"
        title="驳回理由会直接展示给企业，请写清具体问题，便于其修改后重提"
      />

      <p class="dlg-company">企业：<b>{{ rejectRow?.companyName }}</b></p>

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

    <!-- ══════ 详情 ══════ -->
    <el-dialog
      :model-value="detail !== null"
      title="企业资质详情"
      width="560px"
      align-center
      @update:model-value="detail = null"
      @closed="detail = null"
    >
      <template v-if="detail">
        <div class="rows">
          <div class="row"><span>企业名称</span><b>{{ detail.companyName }}</b></div>
          <div v-if="detail.industry" class="row"><span>所属行业</span><b>{{ detail.industry }}</b></div>
          <div v-if="detail.introduction" class="row"><span>企业介绍</span><p>{{ detail.introduction }}</p></div>
          <div v-if="detail.workplace" class="row"><span>工作环境</span><p>{{ detail.workplace }}</p></div>
          <div v-if="detail.perks" class="row"><span>福利待遇</span><p>{{ detail.perks }}</p></div>
          <div class="row"><span>登录账号</span><b>{{ detail.username || '-' }}</b></div>
          <div class="row">
            <span>审核状态</span><StatusTag :status="detail.auditStatus" />
          </div>
          <div v-if="detail.rejectReason" class="row">
            <span>驳回理由</span><b class="danger">{{ detail.rejectReason }}</b>
          </div>
        </div>

        <h4>营业执照</h4>
        <CompanyLicensePreview v-if="detail.licenseUrl" :company-id="detail.id" />
        <p v-else class="muted">企业未上传营业执照</p>
      </template>

      <template #footer>
        <el-button @click="detail = null">关闭</el-button>
        <template v-if="detail?.auditStatus === 'PENDING'">
          <!-- ⚠️ 先把 detail 存进局部变量再关弹窗：直接写 `detail = null; approve(detail)`
               会读到 null 而抛错（踩过一次） -->
          <el-button type="danger" plain @click="rejectFromDetail">驳回</el-button>
          <el-button type="success" @click="approveFromDetail">通过</el-button>
        </template>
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

.company-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.avatar {
  width: 34px;
  height: 34px;
  flex-shrink: 0;
  border-radius: $radius-sm;
  display: grid;
  place-items: center;
  font-size: 15px;
  font-weight: 700;
  color: #fff;
  background: $dark-gradient;
}

.cc-body {
  min-width: 0;

  b {
    display: block;
    font-size: 13.5px;
    color: $ink;
    @include ellipsis;
  }
}

.muted {
  font-size: 12px;
  color: $text-muted;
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

/* 驳回弹窗 */
.mb16 {
  margin-bottom: 16px;
}

.mt12 {
  margin-top: 12px;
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

/* 详情弹窗 */
.rows {
  display: grid;
  gap: 12px;
  margin-bottom: 16px;
}

.row {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 13.5px;

  > span {
    width: 76px;
    flex-shrink: 0;
    color: $text-secondary;
  }

  b {
    color: $ink;
    font-weight: 500;

    &.danger {
      color: $status-red;
    }
  }
}

h4 {
  margin: 0 0 8px;
  font-size: 13.5px;
  color: $ink;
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
