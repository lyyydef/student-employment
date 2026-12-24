<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import ListPagination from '@/components/ListPagination.vue'
import ListBatchBar from '@/components/ListBatchBar.vue'
import { useListBatch } from '@/composables/useListBatch'
import { computed, onMounted, reactive, ref, shallowReactive } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { DataAnalysis, Refresh, Search } from '@element-plus/icons-vue'
import ApplicationCoach from '@/components/ApplicationCoach.vue'
import InterviewRescheduleDialog from '@/components/InterviewRescheduleDialog.vue'
import StatusTag from '@/components/StatusTag.vue'
import { applicationsApi, type ApplicationVO, type MajorInsight, type ResumeEffect } from '@/api/application'
import InterviewPracticeDialog from '@/components/InterviewPracticeDialog.vue'
import InterviewChoice from '@/components/InterviewChoice.vue'
import { interviewsApi, INTERVIEW_CONFIRM_DAYS, type InterviewVO } from '@/api/interview'
import { APPLICATION_STATUS_OPTIONS } from '@/constants'
import { addDays, formatCountdown, formatDate, formatDateTime } from '@/utils/format'

/**
 * 我的投递（投递流水）
 *
 * 🎤 答辩可讲：投递状态机在前端是"只读呈现"，**不自行推断状态**——
 *   8 个状态、允许的动作都由后端状态模式（ApplicationState 的 6 个实现类）决定：
 *   · 撤回：仅 SUBMITTED / VIEWED（否则后端 1004）
 *   · 接受/拒绝 Offer：仅 OFFER_PENDING
 *   · 确认面试邀约：仅 PENDING_CONFIRM（幂等；超 3 天返回 1003）
 *   前端按状态显隐按钮，是"把后端的守卫条件画出来"，而不是自己发明规则。
 *
 * 面试轮次采用**懒加载**（展开行时才请求），列表快、详情深——渐进式披露。
 */
const router = useRouter()
const route = useRoute()

const state = reactive({
  status: ['OFFER_PENDING','INTERVIEWING'].includes(String(route.query.status)) ? String(route.query.status) : '',
  pageNum: 1,
  pageSize: 10,
})
const list = ref<ApplicationVO[]>([])
const total = ref(0)
const loading = ref(false)
const analysisSection = ref<HTMLElement | null>(null)
let expandedIds = new Set<number>()
const recordsCache = ref<Record<number, InterviewVO[]>>({})
const recordRequests = shallowReactive(new Map<number, Promise<InterviewVO[]>>())

function showAnalysis() {
  analysisSection.value?.scrollIntoView({ block: 'start' })
  analysisSection.value?.focus({ preventScroll: true })
}

async function fetchList() {
  loading.value = true
  try {
    const res = await applicationsApi.list({
      pageNum: state.pageNum,
      pageSize: state.pageSize,
      status: (state.status || undefined) as never,
    })
    list.value = res.list
    total.value = res.total
    // 展开的行保留已显示的记录，并在后台重新读取。
    const expanded = res.list.filter((row) => expandedIds.has(row.id))
    expandedIds = new Set(expanded.map((row) => row.id))
    for (const id of Object.keys(recordsCache.value).map(Number)) {
      if (!expandedIds.has(id)) delete recordsCache.value[id]
    }
    for (const id of recordRequests.keys()) {
      if (!expandedIds.has(id)) recordRequests.delete(id)
    }
    for (const row of expanded) void loadRecords(row.id, true)
  } catch {
    list.value = []
    total.value = 0
    expandedIds.clear()
  } finally {
    loading.value = false
  }
}

function changeStatus() {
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

/* ── 撤回（仅 SUBMITTED / VIEWED，后端 1004 兜底）── */
const canWithdraw = (row: ApplicationVO) => ['SUBMITTED', 'VIEWED'].includes(row.status)

async function withdraw(row: ApplicationVO) {
  try {
    await ElMessageBox.confirm(
      `确定撤回对「${row.jobTitle}」的投递吗？撤回后该职位进入 7 天冷却期，期间不可再投。`,
      '撤回投递',
      {
        type: 'warning',
        confirmButtonText: '确认撤回',
        cancelButtonText: '再想想',
        center: true,
      },
    )
  } catch {
    return
  }
  try {
    await applicationsApi.withdraw(row.id)
    ElMessage.success('已撤回')
    fetchList()
  } catch {
    /* 1004 等由 request 层提示 */
  }
}

/* ── Offer 确认 / 拒绝（终面通过后自动进入 OFFER_PENDING）── */
async function confirmOffer(row: ApplicationVO, accept: boolean) {
  const tip = accept
    ? `接受「${row.companyName}」的 Offer？接受后状态变为「已录用」，不可撤销。`
    : `拒绝「${row.companyName}」的 Offer？该投递将标记为未通过，且不可恢复。`
  try {
    await ElMessageBox.confirm(tip, accept ? '接受 Offer' : '拒绝 Offer', {
      type: accept ? 'success' : 'warning',
      confirmButtonText: accept ? '确认接受' : '确认拒绝',
      cancelButtonText: '取消',
      center: true,
    })
  } catch {
    return
  }
  try {
    await applicationsApi.confirmOffer(row.id, accept)
    ElMessage.success(accept ? '🎉 恭喜！已确认接受 Offer' : '已拒绝该 Offer')
    fetchList()
  } catch {
    /* request 层已提示 */
  }
}

/* ── 面试进度（展开行懒加载 + 待确认轮次可直接确认）── */
const rescheduleTarget = ref<{ app: ApplicationVO; interview: InterviewVO } | null>(null)

async function loadRecords(id: number, force = false) {
  if (!force && (recordsCache.value[id] || recordRequests.has(id))) return
  const request = interviewsApi.records(id)
  recordRequests.set(id, request)
  try {
    const records = await request
    if (recordRequests.get(id) === request) recordsCache.value[id] = records
  } catch {
    // 请求层已提示。保留已有记录，让用户仍能查看面试进度。
  } finally {
    if (recordRequests.get(id) === request) recordRequests.delete(id)
  }
}

function changeExpanded(row: ApplicationVO, expanded: ApplicationVO[] | boolean) {
  if (!Array.isArray(expanded)) return
  expandedIds = new Set(expanded.map((item) => item.id))
  if (expandedIds.has(row.id)) void loadRecords(row.id)
}

function openReschedule(row: ApplicationVO, interview: InterviewVO) {
  rescheduleTarget.value = { app: row, interview }
  void loadRecords(row.id, true)
}

async function confirmInterview(row: ApplicationVO, iv: InterviewVO, selectedTime?: string) {
  try {
    const confirmed = await interviewsApi.confirm(iv.id, selectedTime)
    recordRequests.delete(row.id)
    const records = recordsCache.value[row.id]
    if (records) recordsCache.value[row.id] = records.map((item) => item.id === confirmed.id ? confirmed : item)
    ElMessage.success(`已确认参加${confirmed.roundName}`)
    await fetchList()
  } catch {
    /* request 层已提示 */
  }
}

/** 邀约确认截止时间 = 邀约时间 + 3 天（TimeoutScanTask.INTERVIEW_CONFIRM_TIMEOUT_DAYS） */
function confirmDeadline(iv: InterviewVO): string {
  const d = addDays(iv.inviteTime, INTERVIEW_CONFIRM_DAYS)
  if (!d) return ''
  return `${formatDate(d, true)} 截止 · 剩余 ${formatCountdown(d)}`
}

const statusOptions = APPLICATION_STATUS_OPTIONS
const hasFilter = computed(() => !!state.status)

/**
 * el-table 的作用域插槽把 row 标注为宽松的 `DefaultRow`（本质是 any-ish 记录），
 * 直接把 row 传给强类型函数会报 TS2345。这里在**一处**做收窄，
 * 让模板里保持可读、类型检查又不被削弱。
 */
const asApp = (row: unknown) => row as ApplicationVO
const major = ref<MajorInsight | null>(null)
const effect = ref<ResumeEffect | null>(null)
const practiceOpen = ref(false)
const practiceApplication = ref<ApplicationVO | null>(null)

function openPractice(row: ApplicationVO) {
  practiceApplication.value = row
  practiceOpen.value = true
}

const batch = useListBatch(list, [
  { label: '撤回投递', selectLabel: '可撤回投递', type: 'danger', eligible: canWithdraw,
    description: '这些职位将进入 7 天冷却期。', apply: (row) => applicationsApi.withdraw(row.id, true) },
], fetchList)

onMounted(() => {
  fetchList()
  applicationsApi.majorInsight().then((value) => { major.value = value }).catch(() => {})
  applicationsApi.resumeEffect().then((value) => { effect.value = value }).catch(() => {})
})
</script>

<template>
  <div class="apps-page">
    <div class="toolbar">
      <div class="left">
        <h2>投递记录</h2>
        <span class="sub">展开一行可看面试进度</span>
      </div>
      <div class="right">
        <el-button plain :icon="DataAnalysis" aria-controls="application-analysis" @click="showAnalysis">
          查看投递分析
        </el-button>
        <el-select
          v-model="state.status"
          placeholder="全部状态"
          clearable
          class="w160"
          @change="changeStatus"
        >
          <el-option v-for="o in statusOptions" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <el-button :icon="Refresh" @click="fetchList">刷新</el-button>
      </div>
    </div>

    <ListBatchBar :batch="batch" :disabled="loading || practiceOpen || rescheduleTarget !== null" />
    <el-table
      v-loading="loading || batch.pending.value" :ref="batch.table" @selection-change="batch.updateSelection"
      :data="list"
      row-key="id"
      class="table"
      @expand-change="changeExpanded"
    >
      <el-table-column v-if="batch.active.value" type="selection" width="48" :selectable="batch.selectable" />
      <!-- 展开：面试进度 -->
      <el-table-column type="expand">
        <template #default="{ row }">
          <div v-loading="recordRequests.has(row.id)" class="expand">
            <template v-if="(recordsCache[row.id]?.length ?? 0) > 0">
              <div class="iv-title">面试进度（初试 → 复试 → 终面，最多三轮）</div>
              <div v-for="iv in recordsCache[row.id]" :key="iv.id" class="iv">
                <div class="iv-round">
                  <span class="round-no">{{ iv.round }}</span>
                  <span class="round-name">{{ iv.roundName }}</span>
                </div>
                <StatusTag :status="iv.status" :desc="iv.statusDesc" />
                <span class="iv-time">
                  🕐 {{ iv.availableTimes?.length ? '待选择面试时间' : iv.interviewTime ? formatDateTime(iv.interviewTime) : '待定' }}
                </span>
                <span v-if="iv.location" class="iv-loc" :title="iv.location">📍 {{ iv.location }}</span>
                <span v-if="iv.rejectionNote" class="iv-loc">未通过原因 · {{ iv.rejectionNote }}</span>
                <template v-if="iv.status === 'PENDING_CONFIRM'">
                  <InterviewChoice v-if="iv.availableTimes?.length" :interview="iv" @choose="confirmInterview(asApp(row),iv,$event)" />
                  <el-button v-else
                    type="primary"
                    size="small"
                    @click="confirmInterview(asApp(row), iv)"
                  >
                    确认参加
                  </el-button>
                  <el-tooltip :content="confirmDeadline(iv)" placement="top">
                    <span class="iv-deadline">⏰ {{ formatCountdown(addDays(iv.inviteTime, 3)) }}</span>
                  </el-tooltip>
                </template>
                <span v-else-if="iv.confirmTime" class="iv-confirm">
                  已于 {{ formatDate(iv.confirmTime, true) }} 确认
                </span>
                <el-button size="small" link type="primary" @click="openReschedule(asApp(row), iv)">
                  面试改期
                </el-button>
              </div>
            </template>
            <div v-else-if="recordsCache[row.id]?.length === 0" class="no-iv">
              暂无面试记录 · 企业查看简历后即可发起邀约
            </div>
          </div>
        </template>
      </el-table-column>

      <el-table-column prop="jobTitle" label="职位" min-width="160">
        <template #default="{ row }">
          <el-button link type="primary" class="job-link" @click="router.push(`/student/jobs/${row.jobId}`)">
            {{ row.jobTitle }}
          </el-button>
        </template>
      </el-table-column>

      <el-table-column prop="companyName" label="企业" min-width="150" show-overflow-tooltip />

      <el-table-column label="薪资" width="110">
        <template #default="{ row }">
          <span class="salary">{{ row.salary || '面议' }}</span>
        </template>
      </el-table-column>

      <el-table-column label="状态" width="140">
        <template #default="{ row }">
          <div class="status-cell">
            <StatusTag :status="row.status" :desc="row.statusDesc" />
            <el-tooltip v-if="row.rejectReasonDesc" :content="row.rejectReasonDesc" placement="top">
              <span class="reason">原因</span>
            </el-tooltip>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="投递时间" width="110">
        <template #default="{ row }">{{ formatDate(row.createTime) }}</template>
      </el-table-column>

      <el-table-column label="操作" width="300" fixed="right">
        <template #default="{ row }">
          <div class="row-actions">
            <el-button size="small" link type="primary" @click="router.push({path:'/student/chat',query:{applicationId:row.id}})">沟通</el-button>
            <el-button size="small" plain @click="openPractice(asApp(row))">练面试</el-button>
            <el-button v-if="['OFFER_PENDING', 'HIRED'].includes(row.status)" size="small" link type="primary"
              @click="router.push({ path: '/student/offers', query: { id: row.id } })">录用详情</el-button>
            <template v-if="row.status === 'OFFER_PENDING'">
              <el-button type="success" size="small" @click="confirmOffer(asApp(row), true)">接受</el-button>
              <el-button type="danger" plain size="small" @click="confirmOffer(asApp(row), false)">拒绝</el-button>
            </template>
            <el-button v-else-if="canWithdraw(asApp(row))" size="small" @click="withdraw(asApp(row))">
              撤回
            </el-button>
          </div>
        </template>
      </el-table-column>

      <template #empty>
        <el-empty
          :description="hasFilter ? '该状态下没有投递记录' : '还没有投递记录，去职位大厅看看吧'"
          :image-size="90"
        >
          <el-button
            v-if="!hasFilter"
            type="primary"
            plain
            :icon="Search"
            @click="router.push('/student/jobs')"
          >
            浏览职位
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

    <section
      id="application-analysis"
      ref="analysisSection"
      class="summary"
      tabindex="-1"
      aria-labelledby="application-analysis-title"
    >
      <header class="summary-head">
        <div>
          <h2 id="application-analysis-title">投递分析</h2>
          <p>根据上面的记录汇总，样本不够时不给比例</p>
        </div>
        <span>共 {{ total }} 条</span>
      </header>
      <div class="summary-grid">
        <ApplicationCoach embedded />
        <div class="side">
          <article v-if="major">
            <h3>同学去向</h3>
            <p v-if="!major.dataSufficient">{{ major.hint }}</p>
            <template v-else>
              <p v-for="item in major.topCompanies.slice(0, 3)" :key="item.name">
                <span>{{ item.name }}</span><b>{{ item.count }}</b>
              </p>
              <p v-if="!major.topCompanies.length">同专业还没有可展示的去向</p>
            </template>
          </article>
          <article v-if="effect">
            <h3>简历效果</h3>
            <p v-if="!effect.comparable">{{ effect.hint }}</p>
            <template v-else>
              <p v-for="item in effect.resumes" :key="item.resumeId">
                <span>{{ item.title }}</span>
                <b>{{ item.viewRate == null ? '—' : `${item.viewRate.toFixed(0)}%` }}</b>
              </p>
            </template>
          </article>
        </div>
      </div>
    </section>

    <InterviewPracticeDialog v-model="practiceOpen" :application="practiceApplication" />
    <InterviewRescheduleDialog
      v-if="rescheduleTarget"
      :interview="recordsCache[rescheduleTarget.app.id]?.find((iv) => iv.id === rescheduleTarget?.interview.id) ?? rescheduleTarget.interview"
      perspective="student"
      :can-edit="rescheduleTarget.app.status === 'INTERVIEWING'"
      @close="rescheduleTarget = null"
    />
  </div>
</template>

<style scoped lang="scss">
.summary {
  margin-top: 18px;
  padding: 16px;
  background: #fff;
  border: 1px solid $border;
  border-radius: $radius;
}

.summary-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;

  h2 {
    margin: 0;
    font-size: 18px;
    color: $ink;
  }

  p,
  span {
    margin: 4px 0 0;
    color: $text-muted;
    font-size: 12.5px;
  }
}

.summary-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.7fr) minmax(220px, 0.8fr);
  gap: 12px;
}

.side {
  display: grid;
  gap: 12px;

  article {
    padding: 12px;
    background: $bg-page;
    border-radius: $radius-sm;
  }

  h3 {
    margin: 0 0 8px;
    font-size: 13.5px;
  }

  p {
    display: flex;
    justify-content: space-between;
    gap: 8px;
    margin: 7px 0 0;
    color: $text-muted;
    font-size: 12.5px;
  }
}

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

.w160 {
  width: 160px;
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

.job-link {
  font-weight: 500;
  text-align: left;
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

.row-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  .el-button { margin: 0; }
}

/* 展开区 */
.expand {
  padding: 6px 20px 12px;
}

.iv-title {
  font-size: 12.5px;
  font-weight: 600;
  color: $ink;
  margin-bottom: 10px;
}

.iv {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  padding: 9px 0;
  font-size: 13px;

  & + .iv {
    border-top: 1px dashed $border;
  }
}

.iv-round {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  flex-shrink: 0;
}

.round-no {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  font-size: 11px;
  font-weight: 700;
  color: #fff;
  background: $dark-gradient;
}

.round-name {
  font-weight: 600;
  color: $ink;
}

.iv-time,
.iv-loc,
.iv-confirm {
  color: $text-secondary;
  font-size: 12.5px;
}

.iv-loc {
  max-width: 220px;
  @include ellipsis;
}

.iv-deadline {
  font-size: 12px;
  color: $warning;
  cursor: help;
}

.no-iv {
  font-size: 12.5px;
  color: $text-muted;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: center;
}

@media (max-width: 980px) {
  .summary-grid {
    grid-template-columns: 1fr;
  }
}
</style>
