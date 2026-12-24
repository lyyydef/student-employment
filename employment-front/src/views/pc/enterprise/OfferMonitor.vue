<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { Refresh } from '@element-plus/icons-vue'
import StatusTag from '@/components/StatusTag.vue'
import ListPagination from '@/components/ListPagination.vue'
import { applicationsApi, type CandidateVO } from '@/api/application'
import { formatDate, formatSalary } from '@/utils/format'
import { useNotificationStore } from '@/stores/notification'

/**
 * Offer 管理
 *
 * 🎤 答辩可讲（一个刻意的设计取舍）：**本页是只读的**。
 *   为什么不做"发放 Offer""撤销 Offer"按钮？因为后端的 Offer 不是企业手动发出的——
 *   它由「终面 PASS」自动产生（InterviewService.feedback 里把投递置为 OFFER_PENDING）。
 *   企业能做的只有"看"，以及被动接收学生确认/拒绝的通知。
 *   与其画两个点了会报错的按钮，不如诚实映射状态机：
 *   页面只提供"查看 + 刷新"，并把"后续动作在学生那边"这件事写清楚。
 *   ——「不画不存在的功能」比"看起来功能齐全"更重要。
 *
 * 两个视角：
 *   待学生确认（OFFER_PENDING）——企业需要盯的部分
 *   已录用（HIRED）——招聘成果
 */
const notifStore = useNotificationStore()

const loading = ref(false)
const pending = ref<CandidateVO[]>([])
const hired = ref<CandidateVO[]>([])
const activeTab = ref('pending')
const pendingPage = reactive({ pageNum: 1, pageSize: 10 })
const hiredPage = reactive({ pageNum: 1, pageSize: 10 })
const summary = reactive({ pending: 0, hired: 0 })

async function fetchAll() {
  loading.value = true
  try {
    const [p, h] = await Promise.all([
      applicationsApi.companyList({ ...pendingPage, status: 'OFFER_PENDING' }),
      applicationsApi.companyList({ ...hiredPage, status: 'HIRED' }),
    ])
    pending.value = p.list
    hired.value = h.list
    summary.pending = p.total
    summary.hired = h.total
  } catch {
    pending.value = []
    hired.value = []
    summary.pending = 0
    summary.hired = 0
  } finally {
    loading.value = false
  }
}

async function refreshAll() {
  await fetchAll()
  notifStore.refresh()
}

onMounted(() => {
  notifStore.refresh()
  notifStore.listen()
  fetchAll()
})
</script>

<template>
  <div class="offer-monitor">
    <div class="toolbar">
      <div class="left">
        <h2>Offer 管理</h2>
        <span class="sub">
          待学生确认 <b>{{ summary.pending }}</b> · 已录用 <b class="accent">{{ summary.hired }}</b>
        </span>
      </div>
      <el-button type="primary" @click="$router.push('/enterprise/onboarding')">查看通知书与入职</el-button>
      <el-button :icon="Refresh" @click="refreshAll">刷新</el-button>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      class="mb16"
      title="Offer 由「终面通过」自动发出，确认期限为 3 天，延期审批和入职确认请进入「录用与入职」"
    >
      <template #default>
        学生确认或拒绝时你会收到实时通知（右上角铃铛），无需在此页操作。
        超过 3 天未确认，系统会自动置为「已拒绝（超时未确认 Offer）」。
      </template>
    </el-alert>

    <el-tabs v-model="activeTab" class="tabs">
      <!-- ══════ 待学生确认 ══════ -->
      <el-tab-pane name="pending">
        <template #label>
          待学生确认
          <el-badge v-if="summary.pending" :value="summary.pending" class="tab-badge" />
        </template>

        <el-table v-loading="loading" :data="pending" class="table">
          <el-table-column label="学生" width="120">
            <template #default="{ row }">
              <div class="student-cell">
                <div class="avatar">{{ (row.studentName || '?').charAt(0) }}</div>
                <span>{{ row.studentName || '未填写' }}</span>
              </div>
            </template>
          </el-table-column>

          <el-table-column prop="jobTitle" label="职位" min-width="160" show-overflow-tooltip />

          <el-table-column label="专业" min-width="140">
            <template #default="{ row }">{{ row.major || '-' }}</template>
          </el-table-column>

          <el-table-column label="学历" width="90">
            <template #default="{ row }">{{ row.education || '-' }}</template>
          </el-table-column>

          <el-table-column label="状态" width="130">
            <template #default="{ row }">
              <StatusTag :status="row.status" :desc="row.statusDesc" />
            </template>
          </el-table-column>

          <el-table-column label="进入待确认" width="120">
            <template #default="{ row }">{{ formatDate(row.updateTime, true) }}</template>
          </el-table-column>

          <template #empty>
            <el-empty description="暂无待确认 Offer" :image-size="80" />
          </template>
        </el-table>
        <ListPagination class="offer-pager" :current-page="pendingPage.pageNum" :page-size="pendingPage.pageSize"
                        :total="summary.pending" :disabled="loading" @current-change="pendingPage.pageNum = $event; fetchAll()"
                        @size-change="pendingPage.pageSize = $event; pendingPage.pageNum = 1; fetchAll()" />
      </el-tab-pane>

      <!-- ══════ 已录用 ══════ -->
      <el-tab-pane name="hired">
        <template #label>
          已录用
          <el-badge v-if="summary.hired" :value="summary.hired" type="success" class="tab-badge" />
        </template>

        <el-table v-loading="loading" :data="hired" class="table">
          <el-table-column label="学生" width="120">
            <template #default="{ row }">
              <div class="student-cell">
                <div class="avatar accent">{{ (row.studentName || '?').charAt(0) }}</div>
                <span>{{ row.studentName || '未填写' }}</span>
              </div>
            </template>
          </el-table-column>

          <el-table-column prop="jobTitle" label="职位" min-width="160" show-overflow-tooltip />

          <el-table-column label="专业" min-width="140">
            <template #default="{ row }">{{ row.major || '-' }}</template>
          </el-table-column>

          <el-table-column label="届别" width="90">
            <template #default="{ row }">
              {{ row.graduationYear ? `${row.graduationYear} 届` : '-' }}
            </template>
          </el-table-column>

          <el-table-column label="录用时间" width="120">
            <template #default="{ row }">{{ formatDate(row.updateTime, true) }}</template>
          </el-table-column>

          <template #empty>
            <el-empty description="暂无已录用学生" :image-size="80" />
          </template>
        </el-table>
        <ListPagination class="offer-pager" :current-page="hiredPage.pageNum" :page-size="hiredPage.pageSize"
                        :total="summary.hired" :disabled="loading" @current-change="hiredPage.pageNum = $event; fetchAll()"
                        @size-change="hiredPage.pageSize = $event; hiredPage.pageNum = 1; fetchAll()" />
      </el-tab-pane>
    </el-tabs>

    <!-- 口径说明 -->
    <div class="foot-note">
      <span>统计口径：本页数据来自企业视角接口，最多展示最近 100 条。</span>
      <span v-if="summary.hired" class="accent">
        🎉 已成功录用 {{ summary.hired }} 人
      </span>
    </div>
  </div>
</template>

<style scoped lang="scss">
.offer-pager { margin-top: 16px; }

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

    b {
      color: $primary;
      font-size: 14px;

      &.accent {
        color: $accent;
      }
    }
  }
}

.mb16 {
  margin-bottom: 16px;
}

.tabs {
  :deep(.el-tabs__header) {
    margin-bottom: 14px;
  }
}

.tab-badge {
  margin-left: 8px;

  :deep(.el-badge__content) {
    position: static;
    transform: none;
    border: none;
  }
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

.student-cell {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 500;
  color: $ink;
}

.avatar {
  width: 28px;
  height: 28px;
  flex-shrink: 0;
  border-radius: 50%;
  display: grid;
  place-items: center;
  font-size: 13px;
  font-weight: 700;
  color: #fff;
  background: $dark-gradient;

  &.accent {
    background: $status-green;
  }
}

.foot-note {
  margin-top: 16px;
  display: flex;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  font-size: 12px;
  color: $text-muted;

  .accent {
    color: $accent;
    font-weight: 500;
  }
}
</style>
