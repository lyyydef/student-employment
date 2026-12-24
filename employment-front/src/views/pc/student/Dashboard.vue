<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowRight, Bell, Document, MagicStick } from '@element-plus/icons-vue'
import StatusTag from '@/components/StatusTag.vue'
import { authApi } from '@/api/auth'
import { applicationsApi, type ApplicationInsight, type ApplicationVO } from '@/api/application'
import { resumesApi, type ResumeVO } from '@/api/resume'
import { notificationsApi, type NotificationVO } from '@/api/notification'
import { useUserStore } from '@/stores/user'
import { useNotificationStore } from '@/stores/notification'
import { parseJsonArray, formatFromNow, formatDate } from '@/utils/format'
import type { EducationItem, ProjectItem } from '@/api/resume'

/**
 * 学生工作台
 *
 * 🎤 答辩可讲：这里的统计**全部由"个人视角接口"在前端聚合**
 *   （applications 分页 + resume + notifications），刻意不去调管理端的
 *   聚合接口 `/admin/statistics/*`——那些接口需要 ADMIN 角色，学生根本无权访问。
 *   数据边界与角色权限模型严格一致，这也是"能调什么"和"该调什么"的区别。
 *
 * ⚠️ 口径诚实标注：投递统计基于最近 100 条（后端 pageSize 上限）。
 *    学生日常投递量远小于 100，够用；若真超过，卡片上会显示"≥"提示。
 */
const router = useRouter()
const userStore = useUserStore()
const notifStore = useNotificationStore()

const loading = ref(true)
const apps = ref<ApplicationVO[]>([])
const insight = ref<ApplicationInsight | null>(null)
const resume = ref<ResumeVO | null>(null)
const recentNotices = ref<NotificationVO[]>([])

/** 是否可能被 100 条上限截断 */
const truncated = ref(false)

const stat = computed(() => ({
  // 累计投递用洞察接口的全量样本，避免 pageSize=100 截断后把总数说小
  total: insight.value?.sampleSize ?? apps.value.length,
  interviewing: apps.value.filter((a) => a.status === 'INTERVIEWING').length,
  offer: apps.value.filter((a) => a.status === 'OFFER_PENDING').length,
  hired: apps.value.filter((a) => a.status === 'HIRED').length,
}))

/**
 * 🎤 简历完成度：结构化三段 + PDF 附件，各占 25%。
 *   这不是为了"好看"——企业查看简历时这四项缺任何一项都会明显降低通过率，
 *   把规则显性化能直接推动学生补齐资料。
 */
const completeness = computed(() => {
  const r = resume.value
  if (!r) return 0
  let c = 0
  if (parseJsonArray<EducationItem>(r.educationJson).length) c += 25
  if (parseJsonArray<ProjectItem>(r.projectJson).length) c += 25
  const skills = parseJsonArray<string>(r.skillJson)
  if (skills.length) c += 25
  if ((r.attachments?.length ?? 0) > 0) c += 25
  return c
})

const missingHints = computed(() => {
  const r = resume.value
  if (!r) return []
  const hints: string[] = []
  if (!parseJsonArray(r.educationJson).length) hints.push('教育经历')
  if (!parseJsonArray(r.projectJson).length) hints.push('项目经历')
  if (!parseJsonArray(r.skillJson).length) hints.push('技能清单')
  if (!(r.attachments?.length ?? 0)) hints.push('PDF 附件')
  return hints
})

/** 需要学生立即处理的投递（待确认 Offer / 待确认面试） */
const todoApps = computed(() =>
  apps.value.filter((a) => a.status === 'OFFER_PENDING').slice(0, 3),
)

const statCards = computed(() => [
  { key: 'total', label: '累计投递', value: stat.value.total, icon: 'TakeawayBox', to: '/student/applications' },
  { key: 'interviewing', label: '面试中', value: stat.value.interviewing, icon: 'SuitcaseLine', to: '/student/applications' },
  { key: 'offer', label: '待确认 Offer', value: stat.value.offer, icon: 'DocumentChecked', to: '/student/applications' },
  { key: 'unread', label: '未读通知', value: notifStore.unread, icon: 'Bell', to: '/student/notifications' },
])

onMounted(async () => {
  notifStore.refresh()
  notifStore.listen()
  const [appsRes, resumeRes, noticesRes, insightRes] = await Promise.allSettled([
    applicationsApi.list({ pageNum: 1, pageSize: 100 }),
    resumesApi.me(),
    notificationsApi.list({ pageNum: 1, pageSize: 5 }),
    applicationsApi.insight(),
  ])
  if (appsRes.status === 'fulfilled') {
    apps.value = appsRes.value.list
    truncated.value = appsRes.value.total > appsRes.value.list.length
  }
  if (resumeRes.status === 'fulfilled') resume.value = resumeRes.value
  if (noticesRes.status === 'fulfilled') recentNotices.value = noticesRes.value.list
  if (insightRes.status === 'fulfilled') insight.value = insightRes.value
  loading.value = false
})

const profileVisible = ref(false)
const profileSaving = ref(false)
const profileForm = reactive({
  realName: '',
  major: '',
  graduationYear: new Date().getFullYear(),
  education: '本科',
})

function openProfile() {
  const p = userStore.profile
  profileForm.realName = p?.realName ?? ''
  profileForm.major = p?.major ?? ''
  profileForm.graduationYear = p?.graduationYear ?? new Date().getFullYear()
  profileForm.education = p?.education || '本科'
  profileVisible.value = true
}

async function saveProfile() {
  if (!profileForm.realName.trim() || !profileForm.major.trim() || !profileForm.education.trim()) {
    ElMessage.warning('姓名、专业和学历都要填写')
    return
  }
  profileSaving.value = true
  try {
    const user = await authApi.updateProfile({
      realName: profileForm.realName.trim(),
      major: profileForm.major.trim(),
      graduationYear: profileForm.graduationYear,
      education: profileForm.education.trim(),
    })
    userStore.setProfile(user)
    profileVisible.value = false
    ElMessage.success('资料已更新，匹配和同专业情报会按新专业计算')
  } catch {
    /* request 层已提示 */
  } finally {
    profileSaving.value = false
  }
}

const profileReady = computed(
  () => !!(userStore.profile?.realName && userStore.profile?.major && userStore.profile?.education),
)
const nextStep = computed(() => {
  if (!profileReady.value) {
    return { label: '先完善资料', to: '', action: openProfile }
  }
  if (completeness.value < 25) {
    return { label: '先写简历', to: '/student/resume' }
  }
  if (!stat.value.total) return { label: '去投第一个职位', to: '/student/jobs' }
  return { label: '看看匹配职位', to: '/student/match' }
})

function goNext() {
  if (nextStep.value.action) nextStep.value.action()
  else router.push(nextStep.value.to)
}

const greeting = computed(() => {
  const h = new Date().getHours()
  if (h < 6) return '夜深了'
  if (h < 11) return '早上好'
  if (h < 14) return '中午好'
  if (h < 18) return '下午好'
  return '晚上好'
})
</script>

<template>
  <div v-loading="loading" class="dashboard">
    <!-- 欢迎条 -->
    <section class="greet">
      <div class="greet-text">
        <h2>{{ greeting }}，{{ userStore.displayName || '同学' }}！</h2>
        <p v-if="userStore.profile?.major">
          {{ userStore.profile.major }}
          <span v-if="userStore.profile.graduationYear">· {{ userStore.profile.graduationYear }} 届</span>
          <span v-if="userStore.profile.education">· {{ userStore.profile.education }}</span>
        </p>
        <p v-else class="muted">专业信息还没填写，完善后智能匹配会更准</p>
      </div>
      <div class="greet-actions">
        <el-button round @click="openProfile">完善资料</el-button>
        <el-button type="primary" round @click="goNext">
          <el-icon class="el-icon--left"><MagicStick /></el-icon>{{ nextStep.label }}
        </el-button>
      </div>
    </section>

    <el-dialog v-model="profileVisible" title="完善个人资料" width="460px" align-center>
      <el-form label-width="84px">
        <el-form-item label="姓名" required>
          <el-input v-model="profileForm.realName" maxlength="50" />
        </el-form-item>
        <el-form-item label="专业" required>
          <el-input v-model="profileForm.major" maxlength="50" placeholder="需与同学填写的专业完全一致" />
        </el-form-item>
        <el-form-item label="毕业年份" required>
          <el-input-number v-model="profileForm.graduationYear" :min="2000" :max="2100" />
        </el-form-item>
        <el-form-item label="学历" required>
          <el-select v-model="profileForm.education">
            <el-option label="专科" value="专科" />
            <el-option label="本科" value="本科" />
            <el-option label="硕士" value="硕士" />
            <el-option label="博士" value="博士" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="profileVisible = false">取消</el-button>
        <el-button type="primary" :loading="profileSaving" @click="saveProfile">保存</el-button>
      </template>
    </el-dialog>

    <!-- 四张统计卡 -->
    <el-row :gutter="16" class="mt">
      <el-col v-for="s in statCards" :key="s.key" :xs="12" :sm="6">
        <el-card class="stat-card" shadow="hover" @click="router.push(s.to)">
          <AppIcon :name="s.icon" size="24"></AppIcon>
          <div class="stat-body">
            <b>{{ s.value }}</b>
            <span>{{ s.label }}</span>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 待处理提醒 -->
    <el-alert
      v-if="todoApps.length"
      type="success"
      :closable="false"
      show-icon
      class="mt"
      title="你收到了 Offer，记得在 3 天内确认哦"
    >
      <template #default>
        <div class="todo-list">
          <span v-for="a in todoApps" :key="a.id" class="todo-item">
            {{ a.companyName }} · {{ a.jobTitle }}
          </span>
          <el-button link type="primary" @click="router.push('/student/applications')">
            前往处理<el-icon class="el-icon--right"><ArrowRight /></el-icon>
          </el-button>
        </div>
      </template>
    </el-alert>

    <el-row :gutter="16" class="mt">
      <!-- 左：简历完成度 + 快捷入口 -->
      <el-col :md="14" :xs="24">
        <el-card shadow="never" class="panel">
          <template #header>
            <div class="panel-head">
              <b><el-icon><Document /></el-icon>简历完善度</b>
              <el-button link type="primary" @click="router.push('/student/resume')">
                去完善<el-icon class="el-icon--right"><ArrowRight /></el-icon>
              </el-button>
            </div>
          </template>

          <div class="progress-row">
            <el-progress
              type="dashboard"
              :percentage="completeness"
              :width="110"
              :stroke-width="9"
              :color="completeness === 100 ? 'var(--status-green)' : 'var(--primary)'"
            >
              <template #default="{ percentage }">
                <div class="progress-inner">
                  <b>{{ percentage }}%</b>
                  <span>完善度</span>
                </div>
              </template>
            </el-progress>

            <div class="progress-side">
              <p v-if="completeness === 100" class="done">
                🎉 简历已完善，企业查看率会明显提升
              </p>
              <template v-else>
                <p class="tip">还差这些内容：</p>
                <div class="chips">
                  <el-tag v-for="h in missingHints" :key="h" type="warning" effect="plain" size="small">
                    {{ h }}
                  </el-tag>
                </div>
              </template>
              <el-button class="mt8" size="small" type="primary" plain @click="router.push('/student/resume')">
                编辑简历
              </el-button>
            </div>
          </div>

          <el-divider />

          <div class="quick">
            <el-button type="primary" plain @click="router.push('/student/resume')">📝 先写简历</el-button>
            <el-button plain @click="router.push('/student/jobs')">🔍 浏览职位</el-button>
            <el-button plain @click="router.push('/student/applications')">📮 我的投递</el-button>
            <el-button plain @click="router.push('/student/career')">我的收藏</el-button>
            <el-button plain @click="router.push('/student/career?tab=preference')">求职意向</el-button>
          </div>
        </el-card>

        <!-- 最近投递快照 -->
        <el-card shadow="never" class="panel">
          <template #header>
            <div class="panel-head">
              <b>📮 最近投递</b>
              <el-button link type="primary" @click="router.push('/student/applications')">
                全部（{{ truncated ? '≥' : '' }}{{ stat.total }}）
                <el-icon class="el-icon--right"><ArrowRight /></el-icon>
              </el-button>
            </div>
          </template>
          <div v-if="apps.length" class="recent">
            <div v-for="a in apps.slice(0, 5)" :key="a.id" class="recent-item">
              <div class="ri-main">
                <span class="ri-title">{{ a.jobTitle }}</span>
                <span class="ri-company">{{ a.companyName }}</span>
              </div>
              <StatusTag :status="a.status" :desc="a.statusDesc" />
              <time class="ri-time">{{ formatDate(a.createTime) }}</time>
            </div>
          </div>
          <el-empty v-else description="还没有投递记录，去职位大厅看看" :image-size="70">
            <el-button type="primary" plain @click="router.push('/student/jobs')">浏览职位</el-button>
          </el-empty>
        </el-card>
      </el-col>

      <!-- 右：最新通知 -->
      <el-col :md="10" :xs="24">
        <el-card shadow="never" class="panel">
          <template #header>
            <div class="panel-head">
              <b><el-icon><Bell /></el-icon>最新通知</b>
              <el-button link type="primary" @click="router.push('/student/notifications')">
                全部<el-icon class="el-icon--right"><ArrowRight /></el-icon>
              </el-button>
            </div>
          </template>
          <div v-if="recentNotices.length" class="notices">
            <div
              v-for="n in recentNotices"
              :key="n.id"
              class="notice"
              :class="{ unread: !n.isRead }"
              @click="router.push('/student/notifications')"
            >
              <span v-if="!n.isRead" class="dot" />
              <span class="n-content">{{ n.content }}</span>
              <time class="n-time">{{ formatFromNow(n.createTime) }}</time>
            </div>
          </div>
          <el-empty v-else description="暂无通知" :image-size="70" />
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<style scoped lang="scss">
/* 欢迎条 */
.greet {
  @include flex-between;
  gap: 16px;
  flex-wrap: wrap;
  padding: 20px 22px;
  border-radius: $radius;
  background: linear-gradient(120deg, $surface, $bg-page);
  border: 1px solid $border;

  h2 {
    font-size: 19px;
    color: $ink;
  }

  p {
    margin-top: 6px;
    font-size: 13px;
    color: $text-secondary;
  }

  .muted {
    color: $text-muted;
  }
}

.mt {
  margin-top: 16px;
}

/* 统计卡 */
.stat-card {
  @include card;
  cursor: pointer;
  transition: all 0.16s ease;

  :deep(.el-card__body) {
    display: flex;
    align-items: center;
    gap: 14px;
    padding: 16px 18px;
  }

  &:hover {
    border-color: $primary;
    box-shadow: $shadow;
    transform: translateY(-2px);
  }
}

.stat-icon {
  font-size: 26px;
  line-height: 1;
}

.stat-body {
  min-width: 0;

  b {
    display: block;
    font-size: 25px;
    line-height: 1.15;
    color: $primary;
    font-variant-numeric: tabular-nums;
  }

  span {
    font-size: 12px;
    color: $text-secondary;
  }
}

.todo-list {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  margin-top: 4px;

  .todo-item {
    font-size: 12.5px;
  }
}

/* 面板 */
.panel {
  @include card;

  & + .panel {
    margin-top: 16px;
  }

  :deep(.el-card__header) {
    padding: 14px 18px;
    border-bottom: 1px solid $border-light;
  }

  :deep(.el-card__body) {
    padding: 18px;
  }

  :deep(.el-divider) {
    margin: 18px 0;
  }
}

.panel-head {
  @include flex-between;

  b {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    font-size: 14.5px;
    color: $ink;
  }
}

/* 完成度 */
.progress-row {
  display: flex;
  align-items: center;
  gap: 24px;
  flex-wrap: wrap;
}

.progress-inner {
  display: grid;
  place-items: center;
  gap: 2px;

  b {
    font-size: 20px;
    color: $ink;
  }

  span {
    font-size: 11px;
    color: $text-muted;
  }
}

.progress-side {
  flex: 1;
  min-width: 180px;

  .tip {
    font-size: 13px;
    color: $text-secondary;
  }

  .done {
    font-size: 13.5px;
    color: $accent;
    font-weight: 500;
  }

  .chips {
    margin-top: 10px;
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
  }
}

.quick {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

/* 最近投递 */
.recent-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 0;
  font-size: 13px;

  & + .recent-item {
    border-top: 1px dashed $border;
  }
}

.ri-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.ri-title {
  color: $ink;
  font-weight: 500;
  @include ellipsis;
}

.ri-company {
  font-size: 12px;
  color: $text-muted;
  @include ellipsis;
}

.ri-time {
  flex-shrink: 0;
  font-size: 12px;
  color: $text-muted;
}

/* 通知 */
.notices {
  display: grid;
  gap: 2px;
}

.notice {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 8px;
  border-radius: $radius-sm;
  cursor: pointer;
  transition: background 0.15s ease;

  & + .notice {
    border-top: 1px solid $border-light;
  }

  &:hover {
    background: $bg-page;
  }

  .dot {
    width: 7px;
    height: 7px;
    border-radius: 50%;
    background: $primary;
    flex-shrink: 0;
  }

  .n-content {
    flex: 1;
    min-width: 0;
    font-size: 13px;
    color: $text-secondary;
    @include ellipsis-lines(2);
  }

  .n-time {
    flex-shrink: 0;
    font-size: 11.5px;
    color: $text-muted;
  }

  &.unread .n-content {
    color: $ink;
    font-weight: 500;
  }
}

@media (max-width: $bp-md) {
  .greet {
    align-items: flex-start;
  }

  .progress-row {
    justify-content: center;
  }
}
</style>
