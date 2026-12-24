<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import ListPagination from '@/components/ListPagination.vue'
import ListBatchBar from '@/components/ListBatchBar.vue'
import { useListBatch } from '@/composables/useListBatch'
import { useLocalPagination } from '@/composables/useLocalPagination'
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Refresh, Tickets } from '@element-plus/icons-vue'
import { jobsApi, type JobVO } from '@/api/job'
import { eventKinds, eventStatuses, recruitingEventsApi, type Attendee, type EventDraft, type RecruitingEvent } from '@/api/recruitingEvent'
import { formatDateTime } from '@/utils/format'

const props = defineProps<{ review?: boolean }>()
const events = ref<RecruitingEvent[]>([])
const loading = ref(false)
const error = ref(false)
const draftOpen = ref(false)
const jobs = ref<JobVO[]>([])
const jobsLoading = ref(false)
const jobsError = ref(false)
const editing = ref<number>()
const saving = ref(false)
const rosterEvent = ref<RecruitingEvent>()
const roster = ref<Attendee[]>([])
const rosterBusy = ref(false)
const rosterError = ref(false)
const rosterOpen = ref(false)
const reviewing = ref<number>()
const selected = ref<RecruitingEvent>()
const detailOpen = ref(false)
const pages = useLocalPagination(events)
const rosterPages = useLocalPagination(roster)
const batch = useListBatch(pages.shown, [
  { label: '通过', selectLabel: '待审核', type: 'success', eligible: (event) => event.status === 'PENDING',
    description: '通过后将在校招日历公开。', apply: (event) => recruitingEventsApi.review(event.id, true, '', true) },
  { label: '驳回', selectLabel: '待审核', type: 'danger', reasonLimit: 255, eligible: (event) => event.status === 'PENDING',
    apply: (event, reason) => recruitingEventsApi.review(event.id, false, reason, true) },
], load)

function blankDraft(): EventDraft {
  return { title: '', kind: 'TALK', startsAt: '', location: '', description: '', jobId: null }
}
const draft = ref<EventDraft>(blankDraft())

async function load() {
  loading.value = true
  error.value = false
  try {
    events.value = await (props.review ? recruitingEventsApi.reviewQueue() : recruitingEventsApi.companyEvents())
  } catch {
    error.value = true
  } finally {
    loading.value = false
  }
}

async function loadJobs() {
  jobsLoading.value = true
  jobsError.value = false
  try {
    const first = await jobsApi.myJobs({ auditStatus: 'APPROVED', pageNum: 1, pageSize: 100 })
    const all = [...first.list]
    for (let page = 2; (page - 1) * first.pageSize < first.total; page++) {
      const next = await jobsApi.myJobs({ auditStatus: 'APPROVED', pageNum: page, pageSize: first.pageSize })
      all.push(...next.list)
    }
    jobs.value = all.filter((job) => job.recruiting !== false)
  } catch {
    jobsError.value = true
  } finally {
    jobsLoading.value = false
  }
}

function openDraft(event?: RecruitingEvent) {
  editing.value = event?.id
  draft.value = event ? {
    title: event.title, kind: event.kind, startsAt: event.startsAt.slice(0, 16),
    location: event.location, description: event.description, jobId: event.jobId,
  } : blankDraft()
  draftOpen.value = true
  void loadJobs()
}

async function submit() {
  if (saving.value) return
  const request = {
    ...draft.value, title: draft.value.title.trim(), location: draft.value.location.trim(),
    description: draft.value.description.trim(),
  }
  if (!request.title || !request.startsAt || !request.location || !request.description) {
    ElMessage.warning('请填写标题、时间、地点和活动介绍')
    return
  }
  saving.value = true
  try {
    if (editing.value) await recruitingEventsApi.resubmit(editing.value, request)
    else await recruitingEventsApi.submit(request)
    draftOpen.value = false
    ElMessage.success('已提交审核')
    await load()
  } catch {
    // 请求层显示校验信息。
  } finally {
    saving.value = false
  }
}

async function decide(event: RecruitingEvent, approved: boolean) {
  reviewing.value = event.id
  try {
    let reason = ''
    if (approved) {
      await ElMessageBox.confirm('通过后，活动会立即出现在公开校招日历。', '通过活动', {
        confirmButtonText: '确认通过', cancelButtonText: '取消',
      })
    } else {
      const result = await ElMessageBox.prompt('原因会展示给提交活动的企业。', '驳回活动', {
        inputValidator: (value: string) => !!value?.trim() && value.trim().length <= 255 || '请输入 1–255 字的原因',
        confirmButtonText: '确认驳回', cancelButtonText: '取消',
      })
      reason = result.value.trim()
    }
    await recruitingEventsApi.review(event.id, approved, reason)
    ElMessage.success(approved ? '活动已公开' : '活动已驳回')
    await load()
  } catch {
    // 取消确认或请求层已提示。
  } finally {
    reviewing.value = undefined
  }
}

function openRoster(event: RecruitingEvent) {
  rosterEvent.value = event
  roster.value = []
  rosterPages.page.value = 1
  rosterOpen.value = true
  void loadRoster()
}

async function loadRoster() {
  const event = rosterEvent.value
  if (!event) return
  rosterBusy.value = true
  rosterError.value = false
  try {
    const attendees = await recruitingEventsApi.roster(event.id)
    if (rosterEvent.value?.id === event.id) roster.value = attendees
  } catch {
    if (rosterEvent.value?.id === event.id) rosterError.value = true
  } finally {
    if (rosterEvent.value?.id === event.id) rosterBusy.value = false
  }
}

onMounted(load)
</script>

<template>
  <section class="manage-events">
    <header class="manage-head">
      <div>
        <h1>{{ review ? '活动审核' : '校招活动' }}</h1>
        <p>{{ review ? '审核企业提交的活动，通过后在首页和校招日历公开。' : '提交宣讲、线上交流或双选会，审核通过后可接受学生报名。' }}</p>
      </div>
      <div class="manage-actions">
        <el-button :icon="Refresh" :loading="loading" @click="load">刷新</el-button>
        <el-button v-if="!review" type="primary" :icon="Plus" @click="openDraft()">新建活动</el-button>
      </div>
    </header>

    <el-alert v-if="error" title="暂时无法加载活动，请刷新重试" type="error" :closable="false" />
    <template v-else>
    <ListBatchBar v-if="review" :batch="batch" :disabled="loading || reviewing !== undefined || detailOpen" />
    <el-table v-loading="loading || batch.pending.value" :data="pages.shown.value" row-key="id"
              :ref="batch.table" :empty-text="loading ? '正在加载…' : '暂无活动'" @selection-change="batch.updateSelection">
      <el-table-column v-if="review && batch.active.value" type="selection" width="48" :selectable="batch.selectable" />
      <el-table-column label="活动" min-width="210">
        <template #default="{ row }">
          <button type="button" class="text-button" @click="selected = row as RecruitingEvent; detailOpen = true">{{ row.title }}</button>
          <small v-if="review">{{ row.companyName }}</small>
        </template>
      </el-table-column>
      <el-table-column label="开始时间" min-width="145">
        <template #default="{ row }">{{ formatDateTime(row.startsAt) }}</template>
      </el-table-column>
      <el-table-column label="类型" width="110">
        <template #default="{ row }">{{ eventKinds[(row as RecruitingEvent).kind] }}</template>
      </el-table-column>
      <el-table-column label="状态" min-width="135">
        <template #default="{ row }">
          <el-tag :type="row.status === 'APPROVED' ? 'success' : row.status === 'REJECTED' ? 'danger' : 'info'">
            {{ eventStatuses[(row as RecruitingEvent).status] }}
          </el-tag>
          <small v-if="row.rejectReason" class="reason">{{ row.rejectReason }}</small>
        </template>
      </el-table-column>
      <el-table-column label="操作" min-width="175">
        <template #default="{ row }">
          <template v-if="review && row.status === 'PENDING'">
            <el-button link type="primary" :disabled="reviewing !== undefined" @click="decide(row as RecruitingEvent, true)">通过</el-button>
            <el-button link type="danger" :disabled="reviewing !== undefined" @click="decide(row as RecruitingEvent, false)">驳回</el-button>
          </template>
          <template v-if="!review">
            <el-button v-if="row.status === 'APPROVED'" link :icon="Tickets" @click="openRoster(row as RecruitingEvent)">报名名单</el-button>
            <el-button v-if="row.status === 'REJECTED'" link type="primary" @click="openDraft(row as RecruitingEvent)">修改并重提</el-button>
          </template>
        </template>
      </el-table-column>
    </el-table>
    <ListPagination class="event-pager" v-bind="pages.props.value" :disabled="batch.pending.value"
                    @current-change="pages.page.value = $event" @size-change="pages.changeSize" />
    </template>

    <el-dialog v-model="detailOpen" title="活动详情" width="min(620px, calc(100% - 32px))">
      <div v-if="selected" class="dialog-details">
        <h2>{{ selected.title }}</h2>
        <p>{{ selected.companyName }} · {{ eventKinds[selected.kind] }}</p>
        <p>{{ formatDateTime(selected.startsAt) }}（北京时间） · {{ selected.location }}</p>
        <p v-if="selected.jobTitle">相关职位 · {{ selected.jobTitle }}</p>
        <p class="description">{{ selected.description }}</p>
      </div>
    </el-dialog>

    <el-dialog v-if="!review" v-model="draftOpen" :title="editing ? '修改活动' : '新建活动'"
               width="min(620px, calc(100% - 32px))" :close-on-click-modal="!saving" :close-on-press-escape="!saving" :show-close="!saving">
      <form class="draft-form" @submit.prevent="submit">
        <label>活动标题<input v-model="draft.title" required maxlength="100" placeholder="例如：研发开放日" /></label>
        <div class="draft-row">
          <label>活动类型
            <select v-model="draft.kind">
              <option v-for="(label, value) in eventKinds" :key="value" :value="value">{{ label }}</option>
            </select>
          </label>
          <label>开始时间（北京时间）<input v-model="draft.startsAt" type="datetime-local" required /></label>
        </div>
        <label>举办地点或线上平台
          <input v-model="draft.location" required maxlength="160" placeholder="例如：图书馆报告厅 / 腾讯会议" />
        </label>
        <label>活动介绍<textarea v-model="draft.description" required maxlength="1500" rows="5" /></label>
        <label>关联在招职位（可选）
          <select v-model="draft.jobId" :disabled="jobsLoading || jobsError">
            <option :value="null">不关联</option>
            <option v-for="job in jobs" :key="job.id" :value="job.id">{{ job.title }}</option>
          </select>
        </label>
        <el-button v-if="jobsError" link @click="loadJobs">职位未加载，点击重试</el-button>
        <div class="draft-actions">
          <el-button :disabled="saving" @click="draftOpen = false">取消</el-button>
          <el-button native-type="submit" type="primary" :loading="saving" :disabled="jobsLoading">提交审核</el-button>
        </div>
      </form>
    </el-dialog>

    <el-dialog v-if="!review" v-model="rosterOpen" :title="rosterEvent?.title + ' · 报名名单'"
               width="min(640px, calc(100% - 32px))">
      <div class="roster-head">
        <span v-if="!rosterError">已报名 {{ roster.length }} 人</span>
        <el-button :icon="Refresh" :loading="rosterBusy" @click="loadRoster">刷新名单</el-button>
      </div>
      <el-alert v-if="rosterError" title="名单加载失败，请刷新重试" type="error" :closable="false" />
      <el-table v-else v-loading="rosterBusy" :data="rosterPages.shown.value" empty-text="暂无报名">
        <el-table-column label="学生" min-width="130"><template #default="{ row }">{{ row.name || `学生 #${row.studentId}` }}</template></el-table-column>
        <el-table-column prop="major" label="专业" min-width="130" />
        <el-table-column label="报名时间" min-width="160"><template #default="{ row }">{{ formatDateTime(row.registeredAt) }}</template></el-table-column>
        <el-table-column label="签到" min-width="150">
          <template #default="{ row }">{{ row.checkedInAt ? formatDateTime(row.checkedInAt) : '未签到' }}</template>
        </el-table-column>
      </el-table>
      <ListPagination v-if="!rosterError" class="event-pager" v-bind="rosterPages.props.value" :disabled="rosterBusy"
                      @current-change="rosterPages.page.value = $event" @size-change="rosterPages.changeSize" />
    </el-dialog>
  </section>
</template>

<style scoped>
.manage-events { color: var(--career-ink); }
.event-pager { margin-top: 16px; }
.manage-head, .manage-actions, .draft-actions, .roster-head { display: flex; align-items: center; gap: 10px; }
.manage-head, .roster-head { justify-content: space-between; margin-bottom: 15px; }
.manage-head { flex-wrap: wrap; }
.manage-head h1 { margin: 0; font-size: 25px; font-weight: 800; }
.manage-head p { margin: 6px 0 0; color: var(--career-muted); }
.text-button { appearance: none; padding: 0; border: 0; color: var(--career-ink); background: transparent; cursor: pointer; font: inherit; font-weight: 750; text-align: left; }
.text-button:hover { text-decoration: underline; }
small { display: block; color: var(--career-muted); overflow-wrap: anywhere; }
.reason { margin-top: 4px; }
.dialog-details h2 { margin: 0 0 10px; font-size: 21px; }
.description { white-space: pre-wrap; overflow-wrap: anywhere; line-height: 1.7; }
.draft-form, .draft-form label { display: grid; gap: 8px; min-width: 0; }
.draft-form { gap: 15px; }
.draft-form label { font-weight: 650; }
.draft-form input, .draft-form textarea, .draft-form select {
  min-width: 0; width: 100%; border: 1px solid var(--career-line); border-radius: 8px;
  background: white; color: var(--career-ink); padding: 9px 11px; font: inherit; font-weight: 400; box-sizing: border-box;
}
.draft-form textarea { resize: vertical; }
.draft-row { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.draft-actions { justify-content: flex-end; }
@media (max-width: 480px) { .draft-row { grid-template-columns: 1fr; } }
</style>
