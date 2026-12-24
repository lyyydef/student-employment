<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showConfirmDialog, showSuccessToast, showToast } from 'vant'
import { authApi } from '@/api/auth'
import StatusTagM from '@/components/mobile/StatusTagM.vue'
import { applicationsApi, type ApplicationInsight, type ApplicationVO } from '@/api/application'
import InterviewPracticeDialog from '@/components/InterviewPracticeDialog.vue'
import InterviewChoice from '@/components/InterviewChoice.vue'
import { notificationTarget, notificationsApi, type NotificationVO } from '@/api/notification'
import InterviewRescheduleDialog from '@/components/InterviewRescheduleDialog.vue'
import PhoneBindingDialog from '@/components/PhoneBindingDialog.vue'
import AccountPasswordDialog from '@/components/AccountPasswordDialog.vue'
import { interviewsApi, INTERVIEW_CONFIRM_DAYS, type InterviewVO } from '@/api/interview'
import { resumesApi } from '@/api/resume'
import { useUserStore } from '@/stores/user'
import { MOBILE_HOME_BY_ROLE } from '@/constants'
import { useNotificationStore } from '@/stores/notification'
import { closeWs } from '@/composables/useWebSocket'
import { addDays, formatCountdown, formatDate, formatFromNow, parseJsonArray } from '@/utils/format'
import type { EducationItem, ProjectItem } from '@/api/resume'

/**
 * H5「我的」
 *
 * 🎤 答辩可讲：移动端**功能边界诚实叙事**——
 *   学生动线全覆盖（投递记录 / 撤回 / 确认 Offer / 面试进度 / 通知 / 简历入口），
 *   但企业与管理端的重表格工作台**引导回 PC**：
 *   "手机上看板，电脑上干活"是边界，不是缺失。
 *
 * 本页把 PC 端三个页面的能力聚合到一个 Tab 里：
 *   MyApplications（投递流水 + 撤回 + Offer 决策）+ InterviewManage（面试确认）+ NotificationCenter
 * 用的仍是同一套 api / store / format 工具，零新增数据层。
 */
const router = useRouter()
const userStore = useUserStore()
const notifStore = useNotificationStore()

const loading = ref(true)
const apps = ref<ApplicationVO[]>([])
const insight = ref<ApplicationInsight | null>(null)
const notices = ref<NotificationVO[]>([])
const showNotices = ref(false)
const showApps = ref(false)
const showPhoneBinding = ref(false)
const passwordDialog = ref<'change' | 'request' | null>(null)
const notificationPage = computed(() => userStore.roleKey === 'TEACHER' ? '/m/teacher/notifications' : userStore.roleKey === 'ADMIN' ? '/m/admin/notifications'
  : userStore.roleKey === 'COMPANY' ? '/m/enterprise/notifications' : '/m/notifications')
const canBindPhone = computed(() => userStore.isLoggedIn && userStore.hasRole(['STUDENT', 'COMPANY']))
/** 已展开面试进度的投递 id 集合 */
const expanded = ref<Set<number>>(new Set())
const practiceOpen = ref(false)
const practiceApplication = ref<ApplicationVO | null>(null)
function openPractice(app: ApplicationVO) {
  practiceApplication.value = app
  practiceOpen.value = true
}
const rescheduleTarget = ref<{ app: ApplicationVO; interview: InterviewVO } | null>(null)
const records = ref<Record<number, InterviewVO[]>>({})

const isStudent = computed(() => userStore.roleKey === 'STUDENT')

/** 简历完善度（与 PC 学生工作台同一算法：三段 + 附件各 25%） */
const completeness = ref(0)

async function load() {
  loading.value = true
  try {
    // ⚠️ 未登录时**必须跳过所有接口调用**（踩坑记录）：
    //    「我的」被标为 public 是为了让未登录用户看到登录引导卡，
    //    但若这里照常请求 /notifications 等接口，后端会返回 401；
    //    请求层的 401 处理（无 refreshToken 时 forceLogout）会把用户
    //    **从 /m/profile 弹到 /m/login**——于是"登录引导卡"永远看不到，
    //    表现为"守卫放行了却还是被踢走"。按登录态短路是最干净的修法。
    if (!userStore.isLoggedIn) return

    if (isStudent.value) {
      const [appRes, resumeRes, insightRes] = await Promise.allSettled([
        applicationsApi.list({ pageNum: 1, pageSize: 100 }),
        resumesApi.me(),
        applicationsApi.insight(),
      ])
      if (insightRes.status === 'fulfilled') insight.value = insightRes.value
      if (appRes.status === 'fulfilled') {
        apps.value = appRes.value.list
        await loadPendingInvites()
      }
      if (resumeRes.status === 'fulfilled') {
        const r = resumeRes.value
        let c = 0
        if (parseJsonArray<EducationItem>(r.educationJson).length) c += 25
        if (parseJsonArray<ProjectItem>(r.projectJson).length) c += 25
        if (parseJsonArray<string>(r.skillJson).length) c += 25
        if ((r.attachments?.length ?? 0) > 0) c += 25
        completeness.value = c
      }
    }
    const noticeRes = await notificationsApi.list({ pageNum: 1, pageSize: 10 }).catch(() => null)
    if (noticeRes) notices.value = noticeRes.list
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  // 红点管道只在已登录时挂载——未登录拉未读数同样会触发 401 → 强制登出
  if (!userStore.isLoggedIn) return
  notifStore.refresh()
  notifStore.listen()
  load()
})

/* ── 面试进度（点击卡片展开时才拉，懒加载）── */
async function toggleRecords(app: ApplicationVO) {
  if (expanded.value.has(app.id)) {
    expanded.value.delete(app.id)
    expanded.value = new Set(expanded.value)
    return
  }
  expanded.value.add(app.id)
  expanded.value = new Set(expanded.value)
  if (records.value[app.id]) return
  try {
    records.value[app.id] = await interviewsApi.records(app.id)
  } catch {
    records.value[app.id] = []
  }
}

async function openReschedule(app: ApplicationVO, interview: InterviewVO) {
  rescheduleTarget.value = { app, interview }
  try {
    records.value[app.id] = await interviewsApi.records(app.id)
  } catch {
    // 保留当前轮次，改期记录仍可独立加载。
  }
}

async function confirmInterview(app: ApplicationVO, iv: InterviewVO, selectedTime?: string) {
  try {
    await interviewsApi.confirm(iv.id, selectedTime)
    showSuccessToast(`已确认参加${iv.roundName}`)
    delete records.value[app.id]
    records.value[app.id] = await interviewsApi.records(app.id)
    load()
  } catch {
    /* request 层已提示 */
  }
}

/* ── 撤回 ── */
async function withdraw(app: ApplicationVO) {
  try {
    await showConfirmDialog({
      title: '撤回投递',
      message: `确定撤回对「${app.jobTitle}」的投递吗？\n撤回后该职位进入 7 天冷却期。`,
      confirmButtonText: '确认撤回',
    })
  } catch {
    return
  }
  try {
    await applicationsApi.withdraw(app.id)
    showSuccessToast('已撤回')
    load()
  } catch {
    /* 1004 等由 request 层提示 */
  }
}

/* ── Offer 决策 ── */
async function decideOffer(app: ApplicationVO, accept: boolean) {
  try {
    await showConfirmDialog({
      title: accept ? '接受 Offer' : '拒绝 Offer',
      message: accept
        ? `接受「${app.companyName}」的 Offer？接受后不可撤销。`
        : `拒绝「${app.companyName}」的 Offer？该投递将标记为未通过。`,
      confirmButtonText: accept ? '确认接受' : '确认拒绝',
    })
  } catch {
    return
  }
  try {
    await applicationsApi.confirmOffer(app.id, accept)
    showSuccessToast(accept ? '🎉 已接受 Offer' : '已拒绝该 Offer')
    load()
  } catch {
    /* request 层已提示 */
  }
}

/* ── 通知 ── */
async function readOne(n: NotificationVO) {
  if (!n.isRead) {
    try {
      await notificationsApi.markRead(n.id)
      n.isRead = 1
      notifStore.refresh()
    } catch {
      /* 忽略 */
    }
  }
  if (n.kind === 'PASSWORD_RESET') {
    showNotices.value = false
    void router.push(notificationPage.value)
    return
  }
  if (notificationTarget(n, true, userStore.roleKey ?? 'STUDENT') === '/m/profile') {
    showNotices.value = false
    showApps.value = true
    if (!apps.value.length) load()
  }
}

async function readAll() {
  try {
    await notificationsApi.readAll()
    notices.value.forEach((n) => {
      n.isRead = 1
    })
    await notifStore.refresh()
    showSuccessToast('已全部标记已读')
  } catch {
    /* 忽略 */
  }
}

async function logout() {
  try {
    await showConfirmDialog({ title: '退出登录', message: '确定要退出当前账号吗？' })
  } catch {
    return
  }
  try {
    await import('@/api/auth').then((m) => m.authApi.logout())
  } catch {
    /* 幂等清理 */
  }
  endSession()
}

function endSession() {
  userStore.clearAuth()
  notifStore.stop()
  closeWs()
  router.replace('/m/login')
}

/** 学生统计 */
const stat = computed(() => ({
  total: apps.value.length,
  interviewing: apps.value.filter((a) => a.status === 'INTERVIEWING').length,
  offer: apps.value.filter((a) => a.status === 'OFFER_PENDING').length,
  hired: apps.value.filter((a) => a.status === 'HIRED').length,
}))

/** 需要处理的高亮项 */
const todoOffers = computed(() => apps.value.filter((a) => a.status === 'OFFER_PENDING'))
const pendingInvites = ref<{ app: ApplicationVO; interview: InterviewVO }[]>([])

async function loadPendingInvites() {
  const candidates = apps.value.filter((a) => a.status === 'INTERVIEWING').slice(0, 8)
  const found: { app: ApplicationVO; interview: InterviewVO }[] = []
  await Promise.all(
    candidates.map(async (app) => {
      try {
        const rows = await interviewsApi.records(app.id)
        records.value[app.id] = rows
        rows
          .filter((iv) => iv.status === 'PENDING_CONFIRM')
          .forEach((interview) => found.push({ app, interview }))
      } catch {
        /* 单条失败不挡住其余待办 */
      }
    }),
  )
  pendingInvites.value = found
}

const profileVisible = ref(false)
const profileSaving = ref(false)
const profileForm = reactive({
  realName: '',
  major: '',
  graduationYear: String(new Date().getFullYear()),
  education: '本科',
})

function openProfile() {
  const p = userStore.profile
  profileForm.realName = p?.realName ?? ''
  profileForm.major = p?.major ?? ''
  profileForm.graduationYear = String(p?.graduationYear ?? new Date().getFullYear())
  profileForm.education = p?.education || '本科'
  profileVisible.value = true
}

async function saveProfile() {
  const year = Number(profileForm.graduationYear)
  if (!profileForm.realName.trim() || !profileForm.major.trim() || !profileForm.education.trim() || !year) {
    showToast('姓名、专业、学历和毕业年份都要填写')
    return
  }
  profileSaving.value = true
  try {
    const user = await authApi.updateProfile({
      realName: profileForm.realName.trim(),
      major: profileForm.major.trim(),
      graduationYear: year,
      education: profileForm.education.trim(),
    })
    userStore.setProfile(user)
    profileVisible.value = false
    showSuccessToast('资料已更新')
  } catch {
    /* request 层已提示 */
  } finally {
    profileSaving.value = false
  }
}

/** 邀约确认截止提示 */
function deadlineText(iv: InterviewVO): string {
  const d = addDays(iv.inviteTime, INTERVIEW_CONFIRM_DAYS)
  return d ? `${formatDate(d, true)} 截止 · 剩余 ${formatCountdown(d)}` : ''
}
</script>

<template>
  <div class="m-profile">
    <!-- 用户头 -->
    <div class="header">
      <div class="avatar">{{ (userStore.displayName || '?').charAt(0) }}</div>
      <div class="h-body">
        <b>{{ userStore.displayName || '未登录' }}</b>
        <span v-if="isStudent && userStore.profile?.major">
          {{ userStore.profile.major }}
          <template v-if="userStore.profile.graduationYear"> · {{ userStore.profile.graduationYear }} 届</template>
        </span>
        <span v-else-if="userStore.roleKey === 'COMPANY'">{{ userStore.profile?.companyName || '企业账号' }}</span>
        <span v-else-if="userStore.roleKey === 'TEACHER'">就业指导老师</span>
        <span v-else-if="userStore.roleKey === 'ADMIN'">平台管理员</span>
        <span v-else>点击下方按钮登录</span>
        <button v-if="isStudent" class="edit-profile" type="button" @click="openProfile">完善资料</button>
      </div>
    </div>

    <van-popup v-model:show="profileVisible" position="bottom" round>
      <van-form class="profile-form" @submit="saveProfile">
        <van-field v-model="profileForm.realName" label="姓名" maxlength="50" required />
        <van-field v-model="profileForm.major" label="专业" maxlength="50" required placeholder="需与同学填写一致" />
        <van-field v-model="profileForm.graduationYear" label="毕业年份" type="digit" required />
        <van-field v-model="profileForm.education" label="学历" required placeholder="本科 / 硕士" />
        <div class="profile-actions">
          <van-button block type="primary" native-type="submit" :loading="profileSaving">保存</van-button>
        </div>
      </van-form>
    </van-popup>

    <!-- ══════ 学生视图 ══════ -->
    <template v-if="isStudent">
      <!-- 投递统计 -->
      <div class="stat-row">
        <div class="stat" @click="showApps = true">
          <b>{{ stat.total }}</b>
          <span>累计投递</span>
        </div>
        <div class="stat" @click="showApps = true">
          <b>{{ stat.interviewing }}</b>
          <span>面试中</span>
        </div>
        <div class="stat" @click="showApps = true">
          <b class="accent">{{ stat.offer }}</b>
          <span>待确认 Offer</span>
        </div>
        <div class="stat">
          <b class="accent">{{ stat.hired }}</b>
          <span>已录用</span>
        </div>
      </div>

      <div v-if="pendingInvites.length" class="todo interview-todo">
        <div class="todo-title">有 {{ pendingInvites.length }} 个面试邀约待确认</div>
        <div v-for="item in pendingInvites" :key="item.interview.id" class="todo-item">
          <div class="ti-main">
            <b>{{ item.app.jobTitle }} · {{ item.interview.roundName }}</b>
            <span>{{ deadlineText(item.interview) }}</span>
          </div>
          <InterviewChoice v-if="item.interview.availableTimes?.length" :interview="item.interview"
                           @choose="confirmInterview(item.app,item.interview,$event)" />
          <van-button v-else size="mini" type="primary" @click="confirmInterview(item.app, item.interview)">
            确认参加
          </van-button>
        </div>
      </div>

      <!-- Offer 待办（移动端最该被推到眼前的） -->
      <div v-if="todoOffers.length" class="todo">
        <div class="todo-title">🎉 你有 {{ todoOffers.length }} 个 Offer 待确认</div>
        <div v-for="a in todoOffers" :key="a.id" class="todo-item">
          <div class="ti-main">
            <b>{{ a.jobTitle }}</b>
            <span>{{ a.companyName }}</span>
          </div>
          <div class="ti-actions">
            <van-button size="mini" type="success" @click="decideOffer(a, true)">接受</van-button>
            <van-button size="mini" type="danger" plain @click="decideOffer(a, false)">拒绝</van-button>
          </div>
        </div>
      </div>

      <!-- 功能入口 -->
      <van-cell-group inset class="cells">
        <van-cell title="学生工作台" is-link to="/m/workbench" />
        <van-cell title="我的收藏" is-link to="/m/career" />
        <van-cell title="AI 求职助手" is-link to="/m/agent" />
        <van-cell title="录用与入职 · 就业证明" is-link to="/m/offers" />
        <van-cell title="求职日历" is-link to="/m/calendar" />
        <van-cell title="招聘沟通" is-link to="/m/chat" :value="notifStore.chatUnread ? notifStore.chatUnread + ' 条未读' : ''" />
        <van-cell title="浏览历史" is-link to="/m/career?tab=history" />
        <van-cell title="求职意向" is-link to="/m/career?tab=preference" />
        <van-cell title="智能匹配" is-link to="/m/match" />
        <van-cell title="我的投递" is-link :value="`${stat.total} 条`" @click="showApps = true" />
        <van-cell title="我的活动" is-link to="/m/my-events" />
        <van-cell title="投递分析" is-link @click="router.push('/m/insight')" />
        <van-cell title="通知消息" is-link @click="showNotices = true">
          <template #value>
            <van-badge v-if="notifStore.hasUnread" :content="notifStore.unread" max="99">
              <span class="badge-holder" />
            </van-badge>
            <span v-else class="muted">暂无未读</span>
          </template>
        </van-cell>
        <van-cell
          v-if="userStore.isLoggedIn"
          title="简历管理"
          is-link
          :value="`完善度 ${completeness}%`"
          @click="router.push('/m/resume')"
        />
        <van-cell title="职位大厅" is-link @click="router.push('/m/jobs')" />
      </van-cell-group>

    </template>

    <!-- ══════ 企业 / 管理员入口 ══════ -->
    <template v-else-if="userStore.isLoggedIn">
      <van-cell-group inset class="cells">
        <van-cell v-if="userStore.roleKey" title="进入工作台" is-link :to="MOBILE_HOME_BY_ROLE[userStore.roleKey]" />
        <van-cell v-if="userStore.roleKey === 'COMPANY'" title="招聘沟通" is-link to="/m/enterprise/chat"
                  :value="notifStore.chatUnread ? notifStore.chatUnread + ' 条未读' : ''" />
        <van-cell v-if="userStore.roleKey === 'COMPANY'" title="人才库" is-link to="/m/enterprise/talent" />
        <van-cell title="职位大厅" is-link @click="router.push('/m/jobs')" />
        <van-cell title="通知消息" is-link @click="showNotices = true">
          <template #value>
            <van-badge v-if="notifStore.hasUnread" :content="notifStore.unread" max="99">
              <span class="badge-holder" />
            </van-badge>
            <span v-else class="muted">暂无未读</span>
          </template>
        </van-cell>
      </van-cell-group>

    </template>

    <!-- ══════ 未登录 ══════ -->
    <div v-else class="guest">
      <van-button type="primary" round block @click="router.push('/m/login')">
        登录 / 注册
      </van-button>
      <p class="guest-tip">登录后可投递职位、查看进度与接收通知</p>
    </div>

    <van-cell-group v-if="userStore.isLoggedIn" inset class="cells">
      <van-cell v-if="canBindPhone" title="登录手机号" is-link @click="showPhoneBinding = true" />
      <van-cell title="修改密码" is-link @click="passwordDialog = 'change'" />
      <van-cell title="申请重置密码" is-link @click="passwordDialog = 'request'" />
    </van-cell-group>
    <PhoneBindingDialog v-if="canBindPhone" v-model="showPhoneBinding" />
    <AccountPasswordDialog v-model="passwordDialog" :account="userStore.profile?.username" @updated="endSession" />

    <!-- 退出登录 -->
    <div v-if="userStore.isLoggedIn" class="logout">
      <van-button round block @click="logout">退出登录</van-button>
    </div>

    <!-- ══════ 投递记录弹层 ══════ -->
    <van-popup v-model:show="showApps" position="bottom" round :style="{ height: '82%' }">
      <div class="popup">
        <div class="popup-head">
          <b>我的投递（{{ apps.length }}）</b>
          <div class="ph-right">
            <van-button size="mini" plain type="primary" to="/m/applications" @click="showApps = false">
              全部投递与筛选
            </van-button>
            <van-icon name="cross" role="button" aria-label="关闭投递记录" @click="showApps = false" />
          </div>
        </div>

        <div class="popup-body">
          <van-loading v-if="loading" class="pl">加载中…</van-loading>

          <van-empty v-else-if="!apps.length" description="还没有投递记录">
            <van-button size="small" type="primary" round @click="showApps = false; router.push('/m/jobs')">
              去看看职位
            </van-button>
          </van-empty>

          <div v-for="a in apps" v-else :key="a.id" class="app-card">
            <div class="ac-top">
              <b @click="router.push(`/m/jobs/${a.jobId}`)">{{ a.jobTitle }}</b>
              <StatusTagM :status="a.status" :desc="a.statusDesc" />
            </div>
            <div class="ac-company">🏢 {{ a.companyName }}</div>
            <van-button plain size="mini" type="primary" @click="router.push({path:'/m/chat',query:{applicationId:a.id}})">联系企业</van-button>
            <div class="ac-meta">
              <span>{{ a.salary || '面议' }}</span>
              <span>{{ formatDate(a.createTime) }}</span>
              <span v-if="a.rejectReasonDesc" class="reason">{{ a.rejectReasonDesc }}</span>
            </div>

            <!-- 面试进度：点击展开（懒加载） -->
            <div
              v-if="['INTERVIEWING', 'OFFER_PENDING', 'HIRED', 'REJECTED'].includes(a.status)"
              class="ac-expand"
              @click="toggleRecords(a)"
            >
              {{ expanded.has(a.id) ? '收起面试进度' : '查看面试进度' }}
              <van-icon :name="expanded.has(a.id) ? 'arrow-up' : 'arrow-down'" />
            </div>

            <div v-if="expanded.has(a.id)" class="iv-list">
              <template v-if="(records[a.id]?.length ?? 0) > 0">
                <div v-for="iv in records[a.id]" :key="iv.id" class="iv">
                  <div class="iv-line">
                    <span class="iv-round">{{ iv.roundName }}</span>
                    <StatusTagM :status="iv.status" :desc="iv.statusDesc" />
                  </div>
                  <div class="iv-time">🕐 {{ iv.availableTimes?.length ? '待选择面试时间' : iv.interviewTime ? formatDate(iv.interviewTime, true) : '待定' }}</div>
                  <div v-if="iv.location" class="iv-loc">📍 {{ iv.location }}</div>
                  <div v-if="iv.rejectionNote" class="iv-loc">未通过原因 · {{ iv.rejectionNote }}</div>
                  <template v-if="iv.status === 'PENDING_CONFIRM'">
                    <InterviewChoice v-if="iv.availableTimes?.length" :interview="iv" @choose="confirmInterview(a,iv,$event)" />
                    <van-button v-else
                      size="small"
                      type="primary"
                      round
                      class="iv-btn"
                      @click="confirmInterview(a, iv)"
                    >
                      确认参加
                    </van-button>
                    <div class="iv-deadline">⏰ {{ deadlineText(iv) }}</div>
                  </template>
                  <van-button size="small" plain class="iv-btn" @click="openReschedule(a, iv)">
                    面试改期
                  </van-button>
                </div>
              </template>
              <div v-else class="iv-empty">暂无面试记录</div>
            </div>

            <!-- 操作 -->
            <div class="ac-actions">
              <template v-if="a.status === 'OFFER_PENDING'">
                <van-button size="small" type="success" round @click="decideOffer(a, true)">接受 Offer</van-button>
                <van-button size="small" type="danger" plain round @click="decideOffer(a, false)">拒绝</van-button>
              </template>
              <van-button
                v-else-if="['SUBMITTED', 'VIEWED'].includes(a.status)"
                size="small"
                round
                @click="withdraw(a)"
              >
                撤回投递
              </van-button>
              <span v-else class="no-action">—</span>
              <van-button size="small" plain round @click="openPractice(a)">练面试</van-button>
            </div>
          </div>
          <div v-if="insight" class="insight-note">
            <b v-if="!insight.dataSufficient">{{ insight.insufficientHint || '暂时给不出可靠结论' }}</b>
            <template v-else>
              <span><b>{{ insight.funnel?.viewed ?? 0 }}</b> 已查看</span>
              <span><b>{{ insight.funnel?.interviewed ?? 0 }}</b> 面试</span>
              <span><b>{{ insight.funnel?.hired ?? 0 }}</b> 录用</span>
            </template>
          </div>
        </div>
      </div>
    </van-popup>

    <InterviewPracticeDialog v-model="practiceOpen" :application="practiceApplication" />

    <!-- ══════ 通知弹层 ══════ -->
    <van-popup v-model:show="showNotices" position="bottom" round :style="{ height: '72%' }">
      <div class="popup">
        <div class="popup-head">
          <b>通知消息</b>
          <div class="ph-right">
            <van-button size="mini" plain type="primary"
                        :to="notificationPage" @click="showNotices = false">通知中心</van-button>
            <van-button v-if="notifStore.hasUnread" size="mini" plain type="primary" @click="readAll">
              全部已读
            </van-button>
            <van-icon name="cross" role="button" aria-label="关闭通知" @click="showNotices = false" />
          </div>
        </div>

        <div class="popup-body">
          <van-empty v-if="!notices.length" description="暂无通知" />
          <div
            v-for="n in notices"
            v-else
            :key="n.id"
            class="notice"
            :class="{ unread: !n.isRead }"
            @click="readOne(n)"
          >
            <span class="n-dot" :class="{ on: !n.isRead }" />
            <div class="n-body">
              <van-tag v-if="n.kind" plain type="primary">{{ n.kind === 'PASSWORD_RESET' ? '密码重置' : '管理员私信' }}</van-tag>
              <p>{{ n.content }}</p>
              <time>{{ formatFromNow(n.createTime) }}</time>
            </div>
          </div>
        </div>
      </div>
    </van-popup>
    <InterviewRescheduleDialog
      v-if="rescheduleTarget"
      :interview="records[rescheduleTarget.app.id]?.find((iv) => iv.id === rescheduleTarget?.interview.id) ?? rescheduleTarget.interview"
      perspective="student"
      :can-edit="rescheduleTarget.app.status === 'INTERVIEWING'"
      @close="rescheduleTarget = null"
    />
  </div>
</template>

<style scoped lang="scss">
.m-profile {
  min-height: 100vh;
  background: $bg-page;
  padding-bottom: 24px;
}

/* 头部 */
.header {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 22px 16px 26px;
  background: $dark-gradient;
  color: #fff;
}

.avatar {
  width: 54px;
  height: 54px;
  flex-shrink: 0;
  border-radius: 50%;
  display: grid;
  place-items: center;
  font-size: 22px;
  font-weight: 700;
  background: rgba(255, 255, 255, 0.22);
  border: 2px solid rgba(255, 255, 255, 0.5);
}

.h-body {
  min-width: 0;

  b {
    display: block;
    font-size: 17px;
  }

  span {
    display: block;
    margin-top: 5px;
    font-size: 12.5px;
    opacity: 0.92;
  }
}

.edit-profile {
  margin-top: 8px;
  padding: 2px 10px;
  border: 1px solid rgba(255, 255, 255, 0.7);
  border-radius: 999px;
  background: transparent;
  color: #fff;
  font-size: 12px;
}

.profile-form {
  padding: 16px 0 24px;
}

.profile-actions {
  padding: 16px;
}

/* 统计 */
.stat-row {
  display: flex;
  margin: -14px 12px 0;
  padding: 14px 0;
  background: #fff;
  border-radius: $radius;
  box-shadow: $shadow-sm;
}

.stat {
  flex: 1;
  text-align: center;

  b {
    display: block;
    font-size: 19px;
    color: $primary;
    font-variant-numeric: tabular-nums;

    &.accent {
      color: $accent;
    }
  }

  span {
    font-size: 11px;
    color: $text-secondary;
  }

  &:active {
    opacity: 0.7;
  }
}

.interview-todo {
  background: rgba($primary, 0.08);
  border-color: rgba($primary, 0.25);
}

/* Offer 待办 */
.todo {
  margin: 12px 12px 0;
  padding: 14px;
  border-radius: $radius;
  background: $surface;
  border: 1px solid rgba($accent, 0.25);
}

.todo-title {
  font-size: 13.5px;
  font-weight: 600;
  color: $ink;
  margin-bottom: 10px;
}

.todo-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 9px 0;

  & + .todo-item {
    border-top: 1px dashed rgba($accent, 0.3);
  }
}

.ti-main {
  min-width: 0;

  b {
    display: block;
    font-size: 13.5px;
    color: $ink;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  span {
    font-size: 12px;
    color: $text-secondary;
  }
}

.ti-actions {
  display: flex;
  gap: 6px;
  flex-shrink: 0;
}

/* 单元格 */
.cells {
  margin-top: 12px;
}

.badge-holder {
  display: inline-block;
  width: 1px;
  height: 1px;
}

.muted {
  font-size: 12.5px;
  color: $text-muted;
}


/* 企业/管理员引导回 PC */

/* 未登录 */
.guest {
  margin: 24px 16px 0;
}

.guest-tip {
  margin-top: 12px;
  text-align: center;
  font-size: 12px;
  color: $text-muted;
}

.logout {
  margin: 20px 16px 0;
}

/* 弹层 */
.popup {
  display: flex;
  flex-direction: column;
  height: 100%;
}

.popup-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 15px 16px;
  border-bottom: 1px solid $border-light;

  b {
    font-size: 15px;
    color: $ink;
  }
}

.ph-right {
  display: flex;
  align-items: center;
  gap: 10px;

  .van-icon {
    font-size: 17px;
    color: $text-muted;
  }
}

.insight-note {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  margin: 12px 0 0;

  span,
  b {
    display: grid;
    justify-items: center;
    padding: 8px 4px;
    background: $bg-page;
    border-radius: 8px;
    color: #606266;
    font-size: 12px;
    font-weight: 400;
  }

  b {
    color: #303133;
    font-size: 16px;
  }
}

.popup-body {
  flex: 1;
  overflow-y: auto;
  -webkit-overflow-scrolling: touch;
  padding: 12px;
}

.pl {
  padding: 30px 0;
  text-align: center;
}

/* 投递卡片 */
.app-card {
  padding: 13px;
  margin-bottom: 10px;
  background: $bg-page;
  border-radius: $radius;
}

.ac-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;

  b {
    font-size: 14.5px;
    color: $primary;
    flex: 1;
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
}

.ac-company {
  margin-top: 7px;
  font-size: 12.5px;
  color: $text-secondary;
}

.ac-meta {
  margin-top: 8px;
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
  font-size: 11.5px;
  color: $text-muted;

  .reason {
    color: $status-red;
  }
}

.ac-expand {
  margin-top: 10px;
  font-size: 12.5px;
  color: $primary;
  display: flex;
  align-items: center;
  gap: 4px;
}

.iv-list {
  margin-top: 10px;
  padding: 10px;
  background: #fff;
  border-radius: $radius-sm;
}

.iv {
  padding: 8px 0;

  & + .iv {
    border-top: 1px dashed $border;
  }
}

.iv-line {
  display: flex;
  align-items: center;
  gap: 8px;

  .iv-round {
    font-size: 13px;
    font-weight: 600;
    color: $ink;
  }
}

.iv-time,
.iv-loc {
  margin-top: 5px;
  font-size: 12px;
  color: $text-secondary;
}

.iv-btn {
  margin-top: 8px;
}

.iv-deadline {
  margin-top: 6px;
  font-size: 11.5px;
  color: $warning;
}

.iv-empty {
  font-size: 12px;
  color: $text-muted;
}

.ac-actions {
  margin-top: 11px;
  display: flex;
  gap: 8px;
}

.no-action {
  font-size: 12px;
  color: $text-muted;
}

/* 通知 */
.notice {
  display: flex;
  gap: 10px;
  padding: 12px 4px;
  border-bottom: 1px solid $border-light;

  &:active {
    background: $bg-page;
  }
}

.n-dot {
  width: 7px;
  height: 7px;
  margin-top: 7px;
  flex-shrink: 0;
  border-radius: 50%;
  background: transparent;
  border: 1px solid $border;

  &.on {
    background: $primary;
    border-color: $primary;
  }
}

.n-body {
  flex: 1;
  min-width: 0;

  p {
    font-size: 13px;
    line-height: 1.7;
    color: $text-secondary;
  }

  time {
    display: block;
    margin-top: 5px;
    font-size: 11.5px;
    color: $text-muted;
  }
}

.notice.unread .n-body p {
  color: $ink;
  font-weight: 500;
}
</style>
