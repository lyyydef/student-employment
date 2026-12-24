<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import ListPagination from '@/components/ListPagination.vue'
import ListBatchBar from '@/components/ListBatchBar.vue'
import { useListBatch } from '@/composables/useListBatch'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Edit, Plus, Refresh, View } from '@element-plus/icons-vue'
import StatusTag from '@/components/StatusTag.vue'
import { jobsApi, type JobVO } from '@/api/job'
import { formatDate, formatSalary } from '@/utils/format'
import type { AuditStatus } from '@/types/api'

/**
 * 职位管理（企业侧）
 *
 * 🎤 答辩可讲：这里把后端的「审核状态机」画成了筛选 Tab——
 *   PENDING（审核中，学生端不可见）/ APPROVED（已通过，学生可见）/ REJECTED（被驳回，可改后重提）
 *   被驳回的职位会展示**驳回理由**，因为"知道为什么被驳回"才能改对，
 *   这是审核闭环能否转起来的关键信息。
 *
 * ⚠️ 展示文案与实现对齐：API文档 说"发布后 status = PENDING"，
 *    而 `Job` 实体的字段名是 `auditStatus`（不是 status），返回体里也是 auditStatus。
 */
const router = useRouter()

const state = reactive({
  auditStatus: '' as AuditStatus | '',
  pageNum: 1,
  pageSize: 10,
})
const list = ref<JobVO[]>([])
const total = ref(0)
const loading = ref(false)

/** 各状态的条数（用于 Tab 角标，让企业一眼看到"有几个在等审核"） */
const counts = reactive({ PENDING: 0, APPROVED: 0, REJECTED: 0, CLOSED: 0, ALL: 0 })

async function fetchList() {
  loading.value = true
  try {
    const res = await jobsApi.myJobs({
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

/** 一次性拉全量（上限 100）用于统计角标，避免为每个 Tab 各发一次请求 */
async function fetchCounts() {
  const statuses = ['PENDING', 'APPROVED', 'REJECTED', 'CLOSED'] as const
  try {
    const [all, ...filtered] = await Promise.all([
      jobsApi.myJobs({ pageSize: 1 }),
      ...statuses.map((auditStatus) => jobsApi.myJobs({ pageSize: 1, auditStatus })),
    ])
    counts.ALL = all.total
    statuses.forEach((status, index) => { counts[status] = filtered[index].total })
  } catch {
    /* 保留上次统计。 */
  }
}

function changeFilter(status: AuditStatus | '') {
  state.auditStatus = status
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

/* ── 预览（用弹窗而非跳详情页：企业需要看的是"学生将看到什么"）── */
const preview = ref<JobVO | null>(null)

const tabs = computed(() => [
  { value: '' as const, label: '全部', count: counts.ALL },
  { value: 'PENDING' as const, label: '审核中', count: counts.PENDING },
  { value: 'APPROVED' as const, label: '已通过', count: counts.APPROVED },
  { value: 'REJECTED' as const, label: '被驳回', count: counts.REJECTED },
  { value: 'CLOSED' as const, label: '已停止', count: counts.CLOSED },
])

/**
 * el-table 作用域插槽把 row 标注为宽松的 `DefaultRow`，直接赋给强类型 ref 会报 TS2740。
 * 在一处做收窄，模板保持可读。
 */
const asJob = (row: unknown) => row as JobVO
const acting = ref<number | null>(null)

async function closeJob(row: JobVO) {
  try {
    await ElMessageBox.confirm(
      `停止招聘后，学生端将看不到《${row.title}》，也不能再投递。已投递的流程不受影响。`,
      '停止招聘',
      { type: 'warning', confirmButtonText: '停止招聘', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  acting.value = row.id
  try {
    await jobsApi.close(row.id)
    ElMessage.success('已停止招聘')
    await refreshAll()
  } catch {
    /* request 层已提示 */
  } finally {
    acting.value = null
  }
}

async function reopenJob(row: JobVO) {
  acting.value = row.id
  try {
    await jobsApi.reopen(row.id)
    ElMessage.success('已提交重审，通过后才会重新公开')
    await refreshAll()
  } catch {
    /* request 层已提示 */
  } finally {
    acting.value = null
  }
}

const batch = useListBatch(list, [
  { label: '停止招聘', selectLabel: '招聘中', type: 'danger', eligible: (row) => row.auditStatus === 'APPROVED',
    apply: (row) => jobsApi.close(row.id, true) },
  { label: '重新开放', selectLabel: '已停止', type: 'success', eligible: (row) => row.auditStatus === 'CLOSED',
    description: '提交重审，通过后才会重新公开。', apply: (row) => jobsApi.reopen(row.id, true) },
], refreshAll)

onMounted(refreshAll)
</script>

<template>
  <div class="job-manage">
    <div class="toolbar">
      <div class="left">
        <h2>职位管理</h2>
        <span class="sub">发布与修改均需管理员审核，审核期间学生端不可见</span>
      </div>
      <div class="right">
        <el-button :icon="Refresh" @click="refreshAll">刷新</el-button>
        <el-button type="primary" :icon="Plus" @click="router.push('/enterprise/jobs/edit')">
          发布职位
        </el-button>
      </div>
    </div>

    <div class="filters">
      <el-radio-group :model-value="state.auditStatus" @change="changeFilter($event as never)">
        <el-radio-button v-for="t in tabs" :key="t.label" :value="t.value">
          {{ t.label }}
          <span class="badge">{{ t.count }}</span>
        </el-radio-button>
      </el-radio-group>
    </div>

    <ListBatchBar :batch="batch" :disabled="loading || acting !== null || preview !== null" />
    <el-table v-loading="loading || batch.pending.value" :ref="batch.table" @selection-change="batch.updateSelection" :data="list" row-key="id" class="table">
      <el-table-column v-if="batch.active.value" type="selection" width="48" :selectable="batch.selectable" />
      <el-table-column prop="title" label="职位名称" min-width="180">
        <template #default="{ row }">
          <span class="title-cell">{{ row.title }}</span>
          <div v-if="row.remainingSlots != null || row.conditions?.deadline" class="text-muted text-xs">
            {{ row.remainingSlots != null ? '剩余 ' + row.remainingSlots + ' 人 ' : '' }}
            {{ row.conditions?.deadline ? row.conditions.deadline + ' 截止' : '' }}
          </div>
        </template>
      </el-table-column>

      <el-table-column label="薪资" width="110">
        <template #default="{ row }">
          <span class="salary">{{ formatSalary(row.salary) }}</span>
        </template>
      </el-table-column>

      <el-table-column label="专业要求" width="150">
        <template #default="{ row }">{{ row.major || '不限' }}</template>
      </el-table-column>

      <el-table-column label="审核状态" width="150">
        <template #default="{ row }">
          <div class="status-cell">
            <StatusTag :status="row.auditStatus" />
            <small v-if="row.auditStatus === 'APPROVED' && row.recruiting === false">
              {{ row.remainingSlots === 0 ? '名额已满' : '招聘已截止' }}
            </small>
            <el-tooltip v-if="row.rejectReason" :content="row.rejectReason" placement="top">
              <span class="reason">驳回理由</span>
            </el-tooltip>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="更新时间" width="120">
        <template #default="{ row }">{{ formatDate(row.updateTime) }}</template>
      </el-table-column>

      <el-table-column label="操作" width="250" fixed="right">
        <template #default="{ row }">
          <el-button size="small" :icon="View" @click="preview = asJob(row)">预览</el-button>
          <el-button
            size="small"
            type="primary"
            plain
            :icon="Edit"
            @click="router.push(`/enterprise/jobs/edit/${row.id}`)"
          >
            编辑
          </el-button>
          <el-button
            v-if="row.auditStatus === 'APPROVED'"
            size="small"
            type="warning"
            plain
            :loading="acting === row.id"
            @click="closeJob(asJob(row))"
          >
            停止招聘
          </el-button>
          <el-button
            v-else-if="row.auditStatus === 'CLOSED'"
            size="small"
            type="success"
            plain
            :loading="acting === row.id"
            @click="reopenJob(asJob(row))"
          >
            重新开放
          </el-button>
        </template>
      </el-table-column>

      <template #empty>
        <el-empty description="还没有职位，发布第一个职位开始招聘吧" :image-size="90">
          <el-button type="primary" plain @click="router.push('/enterprise/jobs/edit')">
            发布职位
          </el-button>
        </el-empty>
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

    <!-- 预览：企业看到的就是学生端的呈现内容 -->
    <el-dialog
      :model-value="preview !== null"
      :title="preview?.title"
      width="640px"
      align-center
      @update:model-value="preview = null"
      @closed="preview = null"
    >
      <template v-if="preview">
        <div class="preview-meta">
          <span class="salary">{{ formatSalary(preview.salary) }}</span>
          <span>{{ preview.major || '专业不限' }}</span>
          <StatusTag :status="preview.auditStatus" />
        </div>

        <JobFacts :job="preview" />
        <h4>职位描述</h4>
        <p class="text">{{ preview.description }}</p>

        <h4>任职要求</h4>
        <p class="text">{{ preview.requirement }}</p>

        <el-alert
          v-if="preview.auditStatus === 'PENDING'"
          type="warning"
          :closable="false"
          show-icon
          class="mt12"
          title="该职位正在等待管理员审核，学生端暂不可见"
        />
        <el-alert
          v-else-if="preview.auditStatus === 'REJECTED'"
          type="error"
          :closable="false"
          show-icon
          class="mt12"
          :title="`驳回理由：${preview.rejectReason || '未填写'}。编辑保存后将重新提交审核`"
        />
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

  .right {
    display: flex;
    gap: 10px;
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

  :deep(.el-table__header th) {
    background: $bg-page;
    color: $text-secondary;
    font-weight: 600;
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

/* 预览弹窗 */
.preview-meta {
  display: flex;
  align-items: center;
  gap: 14px;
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
</style>
