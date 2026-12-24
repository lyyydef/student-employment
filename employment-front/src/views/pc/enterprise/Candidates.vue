<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import RejectionReasonInput from '@/components/RejectionReasonInput.vue'
import InterviewOptions from '@/components/InterviewOptions.vue'
import { talentApi } from '@/api/hiring'
import { useRouter } from 'vue-router'
import ListPagination from '@/components/ListPagination.vue'
import ListBatchBar from '@/components/ListBatchBar.vue'
import { useListBatch } from '@/composables/useListBatch'
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Calendar, Download, Refresh, Search, User } from '@element-plus/icons-vue'
import StatusTag from '@/components/StatusTag.vue'
import { applicationsApi, type AttachmentVO, type CandidateVO } from '@/api/application'
import { jobsApi, type JobVO } from '@/api/job'
import { interviewsApi } from '@/api/interview'
import { pickDegree, pickProjectDesc, type EducationItem, type InternshipItem, type ProjectItem } from '@/api/resume'
import { downloadAuthed } from '@/utils/download'
import { formatDate, formatSize, parseJsonArray, parseSkills } from '@/utils/format'
import { APPLICATION_STATUS_OPTIONS } from '@/constants'

/**
 * 候选人管理
 *
 * 🎤 答辩可讲：本页承载「查看即状态流转」——
 *   点「查看简历」会调 `PUT /applications/{id}/view`，
 *   后端把 SUBMITTED 置为 VIEWED（**幂等**）并**异步推送通知给学生**
 *   （"企业已查看您对职位《X》的投递"）。所以这个动作是跨端联动的：
 *   企业这边点一下，学生那边铃铛就会亮。
 *   连带的业务含义：只有 VIEWED 及之后的状态才允许发起面试邀约
 *   （`InterviewService.invite` 里校验），因此"邀请面试"按钮在非 VIEWED 时置灰。
 *
 * ⚠️ 简历字段兼容：`educationJson` / `projectJson` 是**学生自由填写的 JSON 字符串**，
 *   键名不统一（种子数据用 education/description，文档示例用 degree/desc），
 *   因此统一走 `pickDegree` / `pickProjectDesc` 容错读取，不让一个键名差异
 *   导致整个简历预览空白。
 */
const loading = ref(false)
const list = ref<CandidateVO[]>([])
const total = ref(0)
const myJobs = ref<JobVO[]>([])

const state = reactive({
  jobId: undefined as number | undefined,
  status: '' as string,
  pageNum: 1,
  pageSize: 10,
})

async function fetchList() {
  loading.value = true
  try {
    const res = await applicationsApi.companyList({
      pageNum: state.pageNum,
      pageSize: state.pageSize,
      jobId: state.jobId,
      status: (state.status || undefined) as never,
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

async function loadMyJobs() {
  try {
    const res = await jobsApi.myJobs({ pageNum: 1, pageSize: 100 })
    myJobs.value = res.list
  } catch {
    /* 非关键路径 */
  }
}

function changeFilter() {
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
  await Promise.all([fetchList(), loadMyJobs()])
}

const screeningBusy = ref<number | null>(null)
const screeningTarget = ref<CandidateVO | null>(null)
const screeningReason = ref('')
const canReject = (row: CandidateVO) => row.status === 'SUBMITTED' || row.status === 'VIEWED'

function rejectScreening(row: CandidateVO) {
  if (!canReject(row) || screeningBusy.value !== null) return
  screeningTarget.value = row
  screeningReason.value = ''
}

async function submitScreening() {
  const row = screeningTarget.value
  const reason = screeningReason.value.trim()
  if (!row || !reason || screeningBusy.value !== null) return
  screeningBusy.value = row.id
  try {
    await applicationsApi.rejectScreening(row.id, reason)
    screeningTarget.value = null
    ElMessage.success('已拒绝投递')
    await fetchList()
  } catch {
    // 保留已填写的原因。
  } finally {
    screeningBusy.value = null
  }
}

/* ══════════ 查看简历（查看即流转 + WS 通知学生）══════════ */
const detail = ref<CandidateVO | null>(null)
const detailVisible = ref(false)
const markingViewed = ref(false)

async function openResume(row: CandidateVO) {
  detail.value = row
  detailVisible.value = true
  // 已在 VIEWED 及之后就没必要重复调用（接口本身幂等，但省一次请求）
  if (row.status !== 'SUBMITTED') return
  markingViewed.value = true
  try {
    await applicationsApi.markViewed(row.id)
    // 本地同步状态，避免为了一个字段重拉整张表
    row.status = 'VIEWED'
    row.statusDesc = '已查看'
    const target = list.value.find((x) => x.id === row.id)
    if (target) {
      target.status = 'VIEWED'
      target.statusDesc = '已查看'
    }
  } catch {
    /* 幂等失败不阻塞预览（request 层已提示） */
  } finally {
    markingViewed.value = false
  }
}

/** 解析简历里的教育/项目/技能（容错键名） */
const parsedResume = computed(() => {
  const row = detail.value
  if (!row) return { education: [], projects: [], internships: [], skills: [], campus: [] }
  return {
    education: parseJsonArray<EducationItem>(row.educationJson),
    projects: parseJsonArray<ProjectItem>(row.projectJson),
    internships: parseJsonArray<InternshipItem>(row.internshipJson),
    skills: parseSkills(row.skillJson),
    campus: parseSkills(row.campusJson),
  }
})

const detailAttachments = computed(() => {
  if (!detail.value) return []
  return detail.value.attachments ?? (detail.value.attachment ? [detail.value.attachment] : [])
})

async function downloadAttachment(attachment: AttachmentVO) {
  try {
    await downloadAuthed(attachment.downloadUrl, attachment.fileName)
  } catch (e) {
    ElMessage.error((e as Error).message)
  }
}

/* ══════════ 发起面试邀约（仅 VIEWED 可用）══════════ */
const inviteVisible = ref(false)
const inviteSaving = ref(false)
const inviteRow = ref<CandidateVO | null>(null)
const inviteForm = reactive({ interviewTime: '', location: '', alternatives: [] as string[] })
const router = useRouter()
async function addTalent(id: number) {
  try {
    await talentApi.add(id)
    ElMessage.success('已加入人才库，原有标签与备注会保留')
  } catch { /* 请求层会显示错误 */ }
}

const canInvite = (row: CandidateVO) => row.status === 'VIEWED'

function openInvite(row: CandidateVO) {
  if (!canInvite(row)) return
  inviteRow.value = row
  inviteForm.interviewTime = ''
  inviteForm.location = ''
  inviteForm.alternatives = []
  inviteVisible.value = true
}

async function submitInvite() {
  if (!inviteForm.interviewTime) {
    ElMessage.warning('请选择面试时间')
    return
  }
  if (!inviteRow.value) return
  inviteSaving.value = true
  try {
    // ⚠️ 时间格式必须是 yyyy-MM-dd HH:mm:ss（后端 @JsonFormat 指定），
    //    所以日期选择器用 value-format 直接产出该格式的字符串
    await interviewsApi.invite(inviteRow.value.id, {
      interviewTime: inviteForm.interviewTime,
      alternativeTimes: inviteForm.alternatives,
      location: inviteForm.location.trim() || undefined,
    })
    ElMessage.success('邀约已发送，等待学生确认（3 天内有效）')
    inviteVisible.value = false
    fetchList()
  } catch {
    /* 400「当前状态不能发起面试邀约」等由 request 层提示 */
  } finally {
    inviteSaving.value = false
  }
}

/** 只允许选未来（含今天）的时间 */
const disabledDate = (d: Date) => d.getTime() < Date.now() - 86400000

const hasFilter = computed(() => !!state.jobId || !!state.status)
const statusOptions = APPLICATION_STATUS_OPTIONS.filter((o) =>
  ['SUBMITTED', 'VIEWED', 'INTERVIEWING', 'OFFER_PENDING', 'HIRED', 'REJECTED'].includes(o.value),
)

/**
 * el-table 作用域插槽把 row 标注为宽松的 `DefaultRow`，直接传给强类型函数会报 TS2345。
 * 在**一处**做收窄，模板保持可读、类型检查不被削弱。
 */
const asCand = (row: unknown) => row as CandidateVO

const batch = useListBatch(list, [
  { label: '筛选拒绝', selectLabel: '可筛选投递', type: 'danger', reasonLimit: 200, templateReason: true, eligible: canReject,
    description: '同一原因将随通知发给每位学生。', apply: (row, reason) => applicationsApi.rejectScreening(row.id, reason, true) },
], fetchList)

onMounted(refreshAll)
</script>

<template>
  <div class="candidates">
    <div class="toolbar">
      <div class="left">
        <h2>候选人管理</h2>
        <span class="sub">共 {{ total }} 份投递 · 点「查看简历」会把状态置为已查看并通知学生</span>
      </div>
      <div class="right">
        <el-select
          v-model="state.jobId"
          placeholder="全部职位"
          clearable
          class="w200"
          @change="changeFilter"
        >
          <el-option v-for="j in myJobs" :key="j.id" :label="j.title" :value="j.id" />
        </el-select>
        <el-select
          v-model="state.status"
          placeholder="全部状态"
          clearable
          class="w150"
          @change="changeFilter"
        >
          <el-option v-for="o in statusOptions" :key="o.value" :label="o.label" :value="o.value" />
        </el-select>
        <el-button :icon="Refresh" @click="refreshAll">刷新</el-button>
      </div>
    </div>

    <el-dialog :model-value="!!screeningTarget" title="筛选拒绝" width="min(520px, calc(100% - 24px))" append-to-body
               :show-close="screeningBusy === null" :close-on-click-modal="screeningBusy === null"
               :close-on-press-escape="screeningBusy === null" @update:model-value="!$event && (screeningTarget = null)">
      <p>填写将发送给 {{ screeningTarget?.studentName || '学生' }} 的原因。</p>
      <RejectionReasonInput v-model="screeningReason" />
      <template #footer>
        <el-button :disabled="screeningBusy !== null" @click="screeningTarget = null">取消</el-button>
        <el-button type="danger" :disabled="!screeningReason.trim()" :loading="screeningBusy !== null"
                   @click="submitScreening">拒绝投递</el-button>
      </template>
    </el-dialog>
    <ListBatchBar :batch="batch" :disabled="loading || screeningTarget !== null || detailVisible || inviteVisible" />
    <el-table v-loading="loading || batch.pending.value" :ref="batch.table" @selection-change="batch.updateSelection" :data="list" row-key="id" class="table">
      <el-table-column v-if="batch.active.value" type="selection" width="48" :selectable="batch.selectable" />
      <el-table-column label="学生" width="120">
        <template #default="{ row }">
          <div class="student-cell">
            <div class="avatar">{{ (row.studentName || '?').charAt(0) }}</div>
            <span>{{ row.studentName || '未填写' }}</span>
          </div>
        </template>
      </el-table-column>

      <el-table-column prop="jobTitle" label="应聘职位" min-width="150" show-overflow-tooltip />

      <el-table-column label="专业" min-width="140">
        <template #default="{ row }">{{ row.major || '-' }}</template>
      </el-table-column>

      <el-table-column label="学历 / 届别" width="130">
        <template #default="{ row }">
          <span class="muted">{{ row.education || '-' }}</span>
          <template v-if="row.graduationYear">
            <span class="muted"> · {{ row.graduationYear }} 届</span>
          </template>
        </template>
      </el-table-column>

      <el-table-column label="附件" width="80">
        <template #default="{ row }">
          <el-tag v-if="row.attachment" size="small" type="success" effect="plain">PDF</el-tag>
          <span v-else class="muted">无</span>
        </template>
      </el-table-column>

      <el-table-column label="状态" width="120">
        <template #default="{ row }">
          <StatusTag :status="row.status" :desc="row.statusDesc" />
        </template>
      </el-table-column>

      <el-table-column label="投递时间" width="110">
        <template #default="{ row }">{{ formatDate(row.createTime) }}</template>
      </el-table-column>

      <el-table-column label="操作" width="280" fixed="right">
        <template #default="{ row }">
          <el-button size="small" type="primary" plain :icon="User" @click="openResume(asCand(row))">
            查看简历
          </el-button>
          <el-tooltip
            :disabled="canInvite(asCand(row))"
            content="仅「已查看」状态的候选人可发起邀约"
            placement="top"
          >
            <span>
              <el-button
                size="small"
                type="success"
                :disabled="!canInvite(asCand(row))"
                @click="openInvite(asCand(row))"
              >
                邀请面试
              </el-button>
            </span>
          </el-tooltip>
          <el-button v-if="canReject(asCand(row))" size="small" link type="danger"
            :disabled="screeningBusy !== null" @click="rejectScreening(asCand(row))">
            筛选拒绝
          </el-button>
          <div class="candidate-actions">
            <el-button size="small" link type="primary" @click="router.push({path:'/enterprise/chat',query:{applicationId:row.id}})">发消息</el-button>
            <el-button v-if="row.status !== 'WITHDRAWN'" size="small" link @click="addTalent(row.id)">加入人才库</el-button>
          </div>
        </template>
      </el-table-column>

      <template #empty>
        <el-empty
          :description="hasFilter ? '当前筛选下没有候选人' : '还没有收到投递'"
          :image-size="90"
        >
          <el-button v-if="hasFilter" type="primary" plain @click="state.jobId = undefined; state.status = ''; changeFilter()">
            清空筛选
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

    <!-- ══════ 简历预览 ══════ -->
    <el-dialog
      v-model="detailVisible"
      :title="`简历 · ${detail?.studentName || '候选人'}`"
      width="680px"
      align-center
      @closed="detail = null"
    >
      <template v-if="detail">
        <el-alert
          :type="detail.snapshotAvailable ? 'info' : 'warning'"
          :closable="false"
          show-icon
          :title="detail.snapshotAvailable
            ? `以下为投递时保存的简历（版本 ${detail.resumeVersion}），后续编辑不会改变该记录。`
            : '该投递早于历史快照功能，无法还原当时的简历与附件。'"
        />
        <div class="resume-head">
          <div class="avatar lg">{{ (detail.studentName || '?').charAt(0) }}</div>
          <div class="rh-body">
            <b>{{ detail.studentName || '未填写姓名' }}</b>
            <div class="rh-meta">
              <span>🎓 {{ detail.education || '学历未填写' }}</span>
              <span>📘 {{ detail.major || '专业未填写' }}</span>
              <span v-if="detail.graduationYear">📅 {{ detail.graduationYear }} 届</span>
            </div>
          </div>
          <StatusTag :status="detail.status" :desc="detail.statusDesc" />
        </div>

        <el-divider />

        <h4>教育经历</h4>
        <div v-if="parsedResume.education.length" class="lines">
          <div v-for="(e, i) in parsedResume.education" :key="i" class="line">
            <b>{{ e.school || '未填写学校' }}</b>
            <span>{{ [e.major, pickDegree(e)].filter(Boolean).join(' · ') || '—' }}</span>
          </div>
        </div>
        <p v-else class="empty">未填写</p>

        <h4>基本信息</h4>
        <p>{{ detail.intention || '求职意向未填写' }}</p>
        <p class="empty">{{ [detail.phone, detail.email, detail.city, detail.github].filter(Boolean).join(' · ') || '联系方式未填写' }}</p>
        <p v-if="detail.summary">{{ detail.summary }}</p>

        <h4>项目经历</h4>
        <div v-if="parsedResume.projects.length" class="lines">
          <div v-for="(p, i) in parsedResume.projects" :key="i" class="line project">
            <b>{{ p.name || '未命名项目' }}</b>
            <span v-if="p.role" class="role">{{ p.role }}</span>
            <p class="proj-desc">{{ pickProjectDesc(p) || '未填写描述' }}</p>
          </div>
        </div>
        <p v-else class="empty">未填写</p>

        <h4>实习经历</h4>
        <div v-if="parsedResume.internships.length" class="lines">
          <div v-for="(item, i) in parsedResume.internships" :key="i" class="line project">
            <b>{{ item.company || '未填写公司' }}</b>
            <span v-if="item.role" class="role">{{ item.role }}</span>
            <p class="proj-desc">{{ item.desc || '未填写描述' }}</p>
          </div>
        </div>
        <p v-else class="empty">未填写</p>

        <h4>技能清单</h4>
        <div v-if="parsedResume.skills.length" class="skills">
          <el-tag v-for="s in parsedResume.skills" :key="s" size="small" effect="plain">{{ s }}</el-tag>
        </div>
        <p v-else class="empty">未填写</p>

        <h4>校园经历与证书</h4>
        <div v-if="parsedResume.campus.length" class="lines">
          <p v-for="(item, i) in parsedResume.campus" :key="i">{{ item }}</p>
        </div>
        <p v-else class="empty">未填写</p>

        <h4 v-if="detail.snapshotAvailable">PDF 附件</h4>
        <div v-for="attachment in detailAttachments" :key="attachment.id" class="att">
          <span class="att-name">📄 {{ attachment.fileName }}</span>
          <span class="att-size">{{ formatSize(attachment.fileSize) }}</span>
          <el-button
            link
            type="primary"
            size="small"
            :icon="Download"
            @click="downloadAttachment(attachment)"
          >
            下载
          </el-button>
        </div>
        <p v-if="detail.snapshotAvailable && !detailAttachments.length" class="empty">投递时未附带 PDF</p>
      </template>

      <template #footer>
        <el-button @click="detailVisible = false">关闭</el-button>
        <el-button
          v-if="detail && canInvite(detail)"
          type="success"
          :icon="Calendar"
          @click="detailVisible = false; openInvite(detail)"
        >
          邀请面试
        </el-button>
      </template>
    </el-dialog>

    <!-- ══════ 邀约 ══════ -->
    <el-dialog
      v-model="inviteVisible"
      :title="`发起面试邀约 · ${inviteRow?.studentName || ''}`"
      width="500px"
      align-center
    >
      <el-alert
        type="info"
        :closable="false"
        show-icon
        class="mb16"
        title="首轮为「初试」；学生需在 3 天内确认，超时自动失效"
      />

      <el-form label-width="92px">
        <el-form-item label="面试时间" required>
          <el-date-picker
            v-model="inviteForm.interviewTime"
            type="datetime"
            class="w100p"
            value-format="YYYY-MM-DD HH:mm:ss"
            placeholder="选择日期时间"
            :disabled-date="disabledDate"
          />
        </el-form-item>
        <InterviewOptions v-model="inviteForm.alternatives" />
        <el-form-item label="地点 / 会议">
          <el-input
            v-model="inviteForm.location"
            maxlength="255"
            placeholder="如：腾讯会议：123-456-789 或 公司 3F 面试间"
          />
        </el-form-item>
      </el-form>

      <p class="invite-tip">
        通过后请在「面试管理」里反馈结果：PASS 会自动推进下一轮（需同时填写下一轮时间），
        终面 PASS 则自动发出 Offer。
      </p>

      <template #footer>
        <el-button @click="inviteVisible = false">取消</el-button>
        <el-button type="primary" :loading="inviteSaving" @click="submitInvite">发送邀约</el-button>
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
    flex-wrap: wrap;
  }
}

.w200 {
  width: 200px;
}
.w150 {
  width: 150px;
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

  &.lg {
    width: 44px;
    height: 44px;
    font-size: 19px;
  }
}

.muted {
  font-size: 12.5px;
  color: $text-muted;
}

.pager {
  margin-top: 16px;
  display: flex;
  justify-content: center;
}

/* 简历预览 */
.resume-head {
  display: flex;
  align-items: center;
  gap: 14px;
}

.rh-body {
  flex: 1;
  min-width: 0;

  b {
    font-size: 15px;
    color: $ink;
  }
}

.rh-meta {
  margin-top: 6px;
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  font-size: 12.5px;
  color: $text-secondary;
}

h4 {
  margin: 16px 0 8px;
  font-size: 14px;
  color: $ink;
}

.lines {
  display: grid;
  gap: 10px;
}

.line {
  font-size: 13px;
  color: $text-secondary;

  b {
    color: $ink;
    margin-right: 8px;
  }
}

.project {
  padding: 10px 12px;
  border-radius: $radius-sm;
  background: $bg-page;
  border: 1px solid $border-light;
}

.role {
  font-size: 12px;
  color: $primary;
}

.proj-desc {
  margin-top: 6px;
  line-height: 1.8;
  white-space: pre-wrap;
}

.skills {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.empty {
  font-size: 12.5px;
  color: $text-muted;
}

.att {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
  flex-wrap: wrap;
}

.att-name {
  color: $ink;
}

.att-size {
  font-size: 12px;
  color: $text-muted;
}

.mb16 {
  margin-bottom: 16px;
}

.invite-tip {
  font-size: 12px;
  line-height: 1.8;
  color: $text-muted;
}
</style>
