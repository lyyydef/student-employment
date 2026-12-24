<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import InterviewRescheduleDialog from '@/components/InterviewRescheduleDialog.vue'
import RejectionReasonInput from '@/components/RejectionReasonInput.vue'
import InterviewOptions from '@/components/InterviewOptions.vue'
import ListPagination from '@/components/ListPagination.vue'
import StatusTag from '@/components/StatusTag.vue'
import { applicationsApi, type CandidateVO } from '@/api/application'
import { interviewsApi, isFinalRound, roundFocus, type InterviewVO } from '@/api/interview'
import { addDays, formatCountdown, formatDate, formatDateTime } from '@/utils/format'
import { INTERVIEW_CONFIRM_DAYS } from '@/api/interview'

/**
 * 面试管理（三轮面试引擎的 UI 表达）
 *
 * 🎤 答辩可讲：**前端不发明任何状态流转，只把后端的引擎画出来。**
 *   · 邀约由「候选人管理」页在 VIEWED 状态发起（首轮=初试）
 *   · 反馈 PASS 且非终面 → 后端**自动 INSERT 下一轮** PENDING_CONFIRM，
 *     所以反馈弹窗里必须一并提交"下一轮时间/地点"——不提交后端会建出
 *     一个没有时间的下一轮，学生无法确认
 *   · 反馈 PASS 且终面 → 后端直接把投递置为 OFFER_PENDING（**Offer 自动发出**），
 *     因此本页没有"发放 Offer"按钮——不画不存在的动作
 *   · 反馈 FAIL → 投递 REJECTED（reason=COMPANY_ELIMINATED），流程终止
 *   · 只有 CONFIRMED 的轮次才能反馈（学生未确认时后端会拒）
 *
 * 本页只列 INTERVIEWING 的投递（面试中的候选人），终态投递不在面试阶段。
 */
const loading = ref(false)
const list = ref<CandidateVO[]>([])
const page = ref(1)
const pageSize = ref(10)
const total = ref(0)
const completed = ref(false)
const expandedIds = ref<string[]>([])
const rowKey = (row: CandidateVO) => String(row.id)
let listRequest = 0

async function fetchList() {
  const request = ++listRequest
  loading.value = true
  try {
    const res = await applicationsApi.companyList({
      pageNum: page.value,
      pageSize: pageSize.value,
      status: completed.value ? undefined : 'INTERVIEWING',
      completedInterviews: completed.value || undefined,
    })
    if (request !== listRequest) return
    const last = Math.max(1, Math.ceil(res.total / pageSize.value))
    if (page.value > last) {
      page.value = last
      await fetchList()
      return
    }
    list.value = res.list
    total.value = res.total
    await Promise.all(list.value.filter((row) => expandedIds.value.includes(rowKey(row))).map(loadRecords))
  } catch {
    // 刷新失败时保留原列表和展开状态，便于重试。
  } finally {
    if (request === listRequest) loading.value = false
  }
}

/* ── 轮次懒加载（展开行时才请求）── */
const recordsCache = ref<Record<number, InterviewVO[]>>({})
const recordsLoading = ref<Record<number, boolean>>({})
const recordRequests = new Map<number, number>()
let recordRequest = 0

async function loadRecords(row: CandidateVO) {
  const request = ++recordRequest
  recordRequests.set(row.id, request)
  recordsLoading.value[row.id] = true
  try {
    const records = await interviewsApi.records(row.id)
    if (recordRequests.get(row.id) === request) recordsCache.value[row.id] = records
  } catch {
    // 保留上一次轮次数据。
  } finally {
    if (recordRequests.get(row.id) === request) {
      recordRequests.delete(row.id)
      recordsLoading.value[row.id] = false
    }
  }
}

function expandChanged(row: CandidateVO, expanded: CandidateVO[] | boolean) {
  if (!Array.isArray(expanded)) return
  expandedIds.value = expanded.map(rowKey)
  if (expandedIds.value.includes(rowKey(row))) void loadRecords(row)
}

function changeHistory() {
  expandedIds.value = []
  page.value = 1
  void fetchList()
}

const rescheduleTarget = ref<{ row: CandidateVO; interview: InterviewVO } | null>(null)

/* ── 反馈结果 ── */
const fbVisible = ref(false)
const fbSaving = ref(false)
const fbRow = ref<CandidateVO | null>(null)
const fbRound = ref<InterviewVO | null>(null)
const formal = ref(false)
const terms = reactive({ pay: '', workplace: '', startsOn: '', probation: '', instructions: '' })
const fbForm = reactive({
  result: 'PASS' as 'PASS' | 'FAIL',
  nextInterviewTime: '',
  nextLocation: '',
  alternatives: [] as string[],
  rejectionNote: '',
  evaluation: '',
})

/** 本轮是否终面（决定要不要填下一轮信息） */
const fbIsFinal = computed(() => (fbRound.value ? isFinalRound(fbRound.value.round) : false))
/** 是否需要填写下一轮安排：PASS 且非终面 */
const needNextRound = computed(() => fbForm.result === 'PASS' && !fbIsFinal.value)
const feedbackFocus = computed(() => fbRound.value ? roundFocus(fbRound.value.round) : undefined)
const previousEvaluation = computed(() => {
  if (!fbRound.value || !fbRow.value) return ''
  return recordsCache.value[fbRow.value.id]?.find((iv) => iv.round === fbRound.value!.round - 1)?.evaluation || ''
})

function openFeedback(row: CandidateVO, iv: InterviewVO) {
  fbRow.value = row
  fbRound.value = iv
  formal.value = false
  Object.assign(terms, { pay: '', workplace: '', startsOn: '', probation: '', instructions: '' })
  fbForm.result = 'PASS'
  fbForm.nextInterviewTime = ''
  fbForm.nextLocation = ''
  fbForm.alternatives = []
  fbForm.rejectionNote = ''
  fbForm.evaluation = ''
  fbVisible.value = true
}

async function submitFeedback() {
  const iv = fbRound.value
  if (!iv) return
  if (fbForm.result === 'FAIL' && !fbForm.rejectionNote.trim()) {
    ElMessage.warning('请填写学生可见的淘汰原因')
    return
  }
  if (needNextRound.value && !fbForm.nextInterviewTime) {
    ElMessage.warning('通过后需要安排下一轮，请选择下一轮面试时间')
    return
  }
  const issue = fbIsFinal.value && fbForm.result === 'PASS' && formal.value
  if (issue && (!terms.pay.trim() || !terms.workplace.trim() || !terms.startsOn || !terms.probation.trim())) {
    ElMessage.warning('请补齐薪资、入职日期、工作地点和试用期')
    return
  }
  fbSaving.value = true
  try {
    await interviewsApi.feedback(iv.id, {
      result: fbForm.result,
      offer: issue ? { ...terms } : undefined,
      nextInterviewTime: needNextRound.value ? fbForm.nextInterviewTime : undefined,
      nextLocation: needNextRound.value ? fbForm.nextLocation.trim() || undefined : undefined,
      alternativeTimes: needNextRound.value ? fbForm.alternatives : undefined,
      rejectionNote: fbForm.result === 'FAIL' ? fbForm.rejectionNote.trim() : undefined,
      evaluation: fbForm.evaluation.trim() || undefined,
    })

    ElMessage.success(
      fbForm.result === 'FAIL'
        ? '已记录淘汰结果，该投递流程结束'
        : fbIsFinal.value
          ? '🎉 终面通过！Offer 已自动发出，等待学生确认'
          : '已通过，下一轮邀约已自动创建',
    )
    fbVisible.value = false

    // 终面 PASS / FAIL 都会让投递离开 INTERVIEWING，需要重拉列表；
    // 非终面 PASS 则投递仍是 INTERVIEWING，只要刷新该行轮次即可。
    if (fbForm.result === 'FAIL' || fbIsFinal.value) {
      await fetchList()
    } else {
      await loadRecords(fbRow.value!)
    }
  } catch {
    /* request 层已提示（如"学生尚未确认邀约，不能反馈"） */
  } finally {
    fbSaving.value = false
  }
}

/** 学生确认截止时间提示 */
function confirmDeadline(iv: InterviewVO): string {
  const d = addDays(iv.inviteTime, INTERVIEW_CONFIRM_DAYS)
  if (!d) return ''
  return `${formatDate(d, true)} 截止 · 剩余 ${formatCountdown(d)}`
}

/** 一行里"当前进行到哪一轮"的摘要 */
function currentRound(row: CandidateVO): string {
  const records = recordsCache.value[row.id]
  if (!records?.length) return '—'
  const active = records.find((r) => ['PENDING_CONFIRM', 'CONFIRMED'].includes(r.status))
  const last = records[records.length - 1]
  const target = active ?? last
  return `${target.roundName} · ${target.statusDesc}`
}

const disabledDate = (d: Date) => d.getTime() < Date.now() - 86400000

/**
 * el-table 作用域插槽把 row 标注为宽松的 `DefaultRow`，直接传给强类型函数会报 TS2345。
 * 在一处做收窄，模板保持可读。
 */
const asCand = (row: unknown) => row as CandidateVO

onMounted(fetchList)
</script>

<template>
  <div class="interview-manage">
    <div class="toolbar">
      <div class="left">
        <h2>面试管理</h2>
        <span class="sub">
          固定轮次：初试 → 复试 → 终面（最多三轮）· 每轮需学生 3 天内确认
        </span>
      </div>
      <div>
        <el-radio-group v-model="completed" @change="changeHistory">
          <el-radio-button :value="false">进行中</el-radio-button>
          <el-radio-button :value="true">已结束</el-radio-button>
        </el-radio-group>
        <el-button :icon="Refresh" :loading="loading" @click="fetchList">刷新</el-button>
      </div>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      class="mb16"
      title="反馈「通过」会自动创建下一轮邀约（需填下一轮时间）；终面通过则自动发出 Offer，无需再手动发放"
    />

    <el-table
      v-loading="loading"
      :data="list"
      :row-key="rowKey"
      :expand-row-keys="expandedIds"
      class="table"
      @expand-change="expandChanged"
    >
      <el-table-column type="expand">
        <template #default="{ row }">
          <div v-loading="recordsLoading[row.id]" class="expand">
            <template v-if="(recordsCache[row.id]?.length ?? 0) > 0">
              <div class="iv-title">面试轮次</div>
              <div v-for="iv in recordsCache[row.id]" :key="iv.id" class="iv">
                <div class="iv-round">
                  <span class="round-no">{{ iv.round }}</span>
                  <span class="round-name">{{ iv.roundName }}</span>
                  <small>{{ roundFocus(iv.round)?.title }}</small>
                </div>

                <StatusTag :status="iv.status" :desc="iv.statusDesc" />

                <span class="iv-time">
                  🕐 {{ iv.availableTimes?.length ? iv.availableTimes.map(t => formatDateTime(t)).join(' / ') : iv.interviewTime ? formatDateTime(iv.interviewTime) : '未安排' }}
                </span>
                <span v-if="iv.location" class="iv-loc" :title="iv.location">📍 {{ iv.location }}</span>
                <div v-if="iv.evaluation">面试评价 · {{ iv.evaluation }}</div>
                <div v-if="iv.rejectionNote">淘汰原因 · {{ iv.rejectionNote }}</div>

                <!-- 只有学生确认后才能反馈（后端硬校验） -->
                <el-button
                  v-if="!completed && iv.status === 'CONFIRMED'"
                  type="primary"
                  size="small"
                  @click="openFeedback(asCand(row), iv)"
                >
                  反馈结果
                </el-button>

                <el-tooltip
                  v-else-if="iv.status === 'PENDING_CONFIRM'"
                  :content="confirmDeadline(iv)"
                  placement="top"
                >
                  <span class="iv-wait">⏳ 等待学生确认（{{ formatCountdown(addDays(iv.inviteTime, 3)) }}）</span>
                </el-tooltip>

                <span v-else-if="iv.feedbackTime" class="iv-done">
                  已于 {{ formatDate(iv.feedbackTime, true) }} 反馈
                </span>
                <el-button size="small" link type="primary" @click="rescheduleTarget = { row: asCand(row), interview: iv }">
                  改期记录
                </el-button>
              </div>
            </template>
            <div v-else-if="!recordsLoading[row.id]" class="no-iv">暂无面试记录</div>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="学生" width="120">
        <template #default="{ row }">
          <div class="student-cell">
            <div class="avatar">{{ (row.studentName || '?').charAt(0) }}</div>
            <span>{{ row.studentName || '未填写' }}</span>
          </div>
        </template>
      </el-table-column>

      <el-table-column prop="jobTitle" label="应聘职位" min-width="150" show-overflow-tooltip />

      <el-table-column label="当前轮次" width="150">
        <template #default="{ row }">
          <span class="muted">{{ currentRound(asCand(row)) }}</span>
        </template>
      </el-table-column>

      <el-table-column label="专业" min-width="130">
        <template #default="{ row }">{{ row.major || '-' }}</template>
      </el-table-column>

      <el-table-column label="投递时间" width="110">
        <template #default="{ row }">{{ formatDate(row.createTime) }}</template>
      </el-table-column>

      <template #empty>
        <el-empty :description="completed ? '暂无已结束的面试' : '暂无面试中的候选人'" :image-size="90">
          <p v-if="!completed" class="empty-tip">在「候选人管理」里对已查看的投递发起面试邀约后，候选人会出现在这里</p>
        </el-empty>
      </template>
    </el-table>

    <ListPagination class="interview-pager" :current-page="page" :page-size="pageSize" :total="total"
                    :disabled="loading || fbSaving" @current-change="page = $event; fetchList()"
                    @size-change="pageSize = $event; page = 1; fetchList()" />
    <InterviewRescheduleDialog
      v-if="rescheduleTarget"
      :interview="recordsCache[rescheduleTarget.row.id]?.find((iv) => iv.id === rescheduleTarget?.interview.id) ?? rescheduleTarget.interview"
      perspective="company"
      :can-edit="rescheduleTarget.row.status === 'INTERVIEWING'"
      @changed="loadRecords(rescheduleTarget.row)"
      @close="rescheduleTarget = null"
    />

    <!-- ══════ 反馈结果 ══════ -->
    <el-dialog
      v-model="fbVisible"
      :title="`面试反馈 · ${fbRow?.studentName || ''} · ${fbRound?.roundName || ''}`"
      width="min(540px,94vw)"
      align-center
    >
      <el-form label-width="96px">
        <el-alert v-if="feedbackFocus" :title="feedbackFocus.detail" type="info" :closable="false" class="mb16" />
        <el-form-item v-if="previousEvaluation" label="上一轮评价">{{ previousEvaluation }}</el-form-item>
        <el-form-item label="本轮评价">
          <el-input v-model="fbForm.evaluation" type="textarea" :rows="3" maxlength="500" show-word-limit
                    :placeholder="feedbackFocus?.evaluation" aria-label="本轮评价" />
        </el-form-item>
        <el-form-item label="本轮结果">
          <el-radio-group v-model="fbForm.result">
            <el-radio value="PASS">通过</el-radio>
            <el-radio value="FAIL">淘汰</el-radio>
          </el-radio-group>
        </el-form-item>

        <!-- PASS 分支 -->
        <template v-if="fbForm.result === 'PASS'">
          <template v-if="fbIsFinal">
            <el-checkbox v-model="formal">随 Offer 发出正式录用通知书</el-checkbox>
            <template v-if="formal">
              <el-form-item label="薪资待遇" required><el-input v-model="terms.pay" maxlength="100" placeholder="如 税前 8,000 元/月，另有餐补" /></el-form-item>
              <el-form-item label="入职日期" required><el-date-picker v-model="terms.startsOn" value-format="YYYY-MM-DD" placeholder="选择日期" /></el-form-item>
              <el-form-item label="工作地点" required><el-input v-model="terms.workplace" maxlength="200" /></el-form-item>
              <el-form-item label="试用期" required><el-input v-model="terms.probation" maxlength="80" placeholder="如 3 个月，或无试用期" /></el-form-item>
              <el-form-item label="报到须知"><el-input v-model="terms.instructions" type="textarea" maxlength="500" show-word-limit /></el-form-item>
            </template>
          </template>
          <el-alert
            v-if="fbIsFinal"
            type="success"
            :closable="false"
            show-icon
            class="mb16"
            title="终面通过：系统将自动发出 Offer，学生需在 3 天内确认"
          />
          <template v-else>
            <el-alert
              type="warning"
              :closable="false"
              show-icon
              class="mb16"
              title="通过后系统会自动创建下一轮邀约，请同时安排下一轮时间"
            />
            <el-form-item label="下一轮时间" required>
              <el-date-picker
                v-model="fbForm.nextInterviewTime"
                type="datetime"
                class="w100p"
                value-format="YYYY-MM-DD HH:mm:ss"
                placeholder="选择下一轮面试时间"
                :disabled-date="disabledDate"
              />
            </el-form-item>
            <InterviewOptions v-model="fbForm.alternatives" />
            <el-form-item label="下一轮地点">
              <el-input
                v-model="fbForm.nextLocation"
                maxlength="255"
                placeholder="如：公司会议室 A / 腾讯会议：123-456-789"
              />
            </el-form-item>
          </template>
        </template>

        <!-- FAIL 分支 -->
        <el-alert
          v-if="fbForm.result === 'FAIL'"
          type="error"
          :closable="false"
          show-icon
          title="淘汰后该投递将标记为「已拒绝（企业淘汰）」，流程终止且不可恢复"
        />
        <el-form-item v-if="fbForm.result === 'FAIL'" label="淘汰原因" required>
          <RejectionReasonInput v-model="fbForm.rejectionNote" />
        </el-form-item>
      </el-form>

      <template #footer>
        <el-button @click="fbVisible = false">取消</el-button>
        <el-button type="primary" :loading="fbSaving" @click="submitFeedback">提交反馈</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
.interview-pager { margin-top: 16px; }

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

.mb16 {
  margin-bottom: 16px;
}

.w100p {
  width: 100%;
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
}

.muted {
  font-size: 12.5px;
  color: $text-muted;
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
.iv-done {
  color: $text-secondary;
  font-size: 12.5px;
}

.iv-loc {
  max-width: 220px;
  @include ellipsis;
}

.iv-wait {
  font-size: 12.5px;
  color: $warning;
  cursor: help;
}

.no-iv {
  font-size: 12.5px;
  color: $text-muted;
}

.empty-tip {
  margin-top: 8px;
  font-size: 12.5px;
  color: $text-muted;
}
</style>
