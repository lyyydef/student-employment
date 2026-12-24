<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  ArrowLeft,
  Briefcase,
  Calendar,
  Check,
  Clock,
  Coin,
  Location,
  School,
  OfficeBuilding,
} from '@element-plus/icons-vue'
import JobCard from '@/components/JobCard.vue'
import JobTagList from '@/components/JobTagList.vue'
import { jobsApi, type JobVO } from '@/api/job'
import { applicationsApi } from '@/api/application'
import { aiStream } from '@/api/ai'
import { resumesApi, type ResumeVO } from '@/api/resume'
import { useUserStore } from '@/stores/user'
import { formatDate, formatSalary } from '@/utils/format'
import type { RoleKey } from '@/types/api'

/**
 * 职位详情（门户 / 学生端**共用同一个组件**）
 *
 * 🎤 答辩可讲：同一个详情页对四种身份呈现四种形态——
 *   游客 → "登录 / 注册后投递"；学生 → "立即投递"（已投过则置灰防重复）；
 *   企业 / 管理员 → 明示"无需投递"。这就是"角色感知单页多态"：
 *   一份模板、一份逻辑，靠 userStore 派生，不复制页面。
 */
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const jobId = computed(() => Number(route.params.id))

const job = ref<JobVO | null>(null)
const loading = ref(true)
const notFound = ref(false)
const applying = ref(false)
const resumes = ref<ResumeVO[]>([])
const resumeId = ref<number>()
/** 当前学生对这份职位的进行中投递（用于把按钮置灰并给出跳转） */
const myApplicationId = ref<number | null>(null)

const similar = ref<JobVO[]>([])

const roleTip = computed(() => {
  const map: Record<RoleKey, string> = {
    STUDENT: '',
    COMPANY: '当前为企业账号，无需投递',
    TEACHER: '指导老师账号无需投递',
    ADMIN: '当前为管理员账号，无需投递',
  }
  return userStore.roleKey ? map[userStore.roleKey] : ''
})

/** 学生端入口用 /student 前缀，保证登录后仍留在工作台内 */
const isStudentZone = computed(() => route.path.startsWith('/student'))
const detailBase = computed(() => (isStudentZone.value ? '/student/jobs' : '/jobs'))

onMounted(async () => {
  try {
    job.value = await jobsApi.detail(jobId.value)
    loadSimilar()
    if (userStore.roleKey === 'STUDENT') {
      await Promise.all([loadMyApplication(), loadResumes()])
    }
  } catch {
    // 公开接口只暴露 APPROVED；404 说明职位不存在或未过审
    notFound.value = true
  } finally {
    loading.value = false
  }
})

async function loadResumes() {
  if (userStore.roleKey !== 'STUDENT') return
  try {
    resumes.value = await resumesApi.list()
    resumeId.value = resumes.value.find((resume) => resume.isDefault)?.id ?? resumes.value[0]?.id
  } catch {
    resumes.value = []
  }
}

async function loadMyApplication() {
  try {
    const res = await applicationsApi.list({ pageNum: 1, pageSize: 100 })
    const active = res.list.find(
      (a) =>
        a.jobId === jobId.value &&
        !['REJECTED', 'WITHDRAWN', 'EXPIRED'].includes(a.status),
    )
    myApplicationId.value = active?.id ?? null
  } catch {
    /* 非关键路径：失败时不阻塞投递按钮 */
  }
}

async function loadSimilar() {
  try {
    const kw = job.value?.major?.trim()
    if (!kw) return
    const res = await jobsApi.list({ pageNum: 1, pageSize: 4, keyword: kw })
    similar.value = res.list.filter((j) => j.id !== jobId.value).slice(0, 3)
  } catch {
    /* 静默 */
  }
}

function goLogin() {
  router.push({ path: '/login', query: { redirect: route.fullPath } })
}

/**
 * 投递
 *
 * 🎤 投递前置：`ApplicationService.apply` 在库里查不到简历行会直接 400
 *   「请先创建简历再投递」。而 `GET /resumes/me` 是**只读不建**的
 *   （API文档 §6.1 说的"首次查看自动建档"与实现不符），所以这里调用
 *   `resumesApi.ensureExists()`——先 GET，缺行就 PUT 一次空简历把行建出来。
 *   这样新注册学生无需先去简历页，也能投出第一份申请。
 */
async function apply() {
  if (!job.value) return
  applying.value = true
  try {
    const resume = await resumesApi.ensureExists()
    if (!resumes.value.length) resumes.value = await resumesApi.list()
    const selected = resumes.value.find((item) => item.id === resumeId.value) ?? resume
    if (!resumesApi.isReady(selected)) {
      ElMessage.warning('简历还是空的，企业现在看不到你。先补一项教育、项目或技能再投')
      router.push('/student/resume')
      return
    }
    await applicationsApi.apply(job.value.id, resumeId.value)
    ElMessage.success('投递成功！进度可在「我的投递」中查看')
    await loadMyApplication()
  } catch {
    /* 1001 限额 / 1002 冷却 / 1004 重复 / 400 无简历 —— request 层映射表已统一翻译 */
  } finally {
    applying.value = false
  }
}

function goMyApplications() {
  router.push('/student/applications')
}

const fitOpen = ref(false)
const fitRunning = ref(false)
const fitText = ref('')
const fitError = ref('')
let fitController: AbortController | null = null

function compareFit() {
  if (!job.value) return
  fitOpen.value = true
  fitRunning.value = true
  fitText.value = ''
  fitError.value = ''
  fitController?.abort()
  fitController = new AbortController()
  aiStream(
    '/ai/job-fit',
    { jobId: job.value.id, resumeId: resumeId.value },
    {
      onDelta: (text) => {
        fitText.value += text
      },
      onDone: () => {
        fitRunning.value = false
      },
      onError: (msg) => {
        fitRunning.value = false
        fitError.value = msg
      },
    },
    fitController.signal,
  )
}

function stopFit() {
  fitController?.abort()
  fitRunning.value = false
}
</script>

<template>
  <div class="detail-page">
    <div class="wrap">
      <el-button link class="back" :icon="ArrowLeft" @click="router.back()">返回</el-button>

      <!-- 骨架屏：首屏不留白 -->
      <el-skeleton v-if="loading" :rows="8" animated class="skeleton" />

      <el-empty v-else-if="notFound" description="职位暂不可用，可能已下架、截止或招满" :image-size="110">
        <el-button type="primary" plain @click="router.push('/jobs')">去看看其他职位</el-button>
      </el-empty>

      <template v-else-if="job">
        <div class="layout">
          <!-- ══════ 左侧主内容 ══════ -->
          <div class="main">
            <el-card class="hero-card" shadow="never">
              <div class="hero-top">
                <div class="hero-info">
                  <h1>{{ job.title }}</h1>
                  <div class="meta">
                    <span class="salary">{{ formatSalary(job.salary) }}</span>
                    <span class="meta-item">
                      <el-icon><OfficeBuilding /></el-icon>{{ job.companyName || '未知企业' }}
                    </span>
                    <span v-if="job.major" class="meta-item">
                      <el-icon><School /></el-icon>{{ job.major }}
                    </span>
                    <span class="meta-item">
                      <el-icon><Clock /></el-icon>发布于 {{ formatDate(job.createTime, true) }}
                    </span>
                  </div>
                  <div class="chips">
                    <el-tag size="small" effect="dark" type="success">审核通过</el-tag>
                    <el-tag size="small" effect="plain" type="info">校招</el-tag>
                    <JobTagList :job="job" :search-to="detailBase" />
                  </div>
                </div>
              </div>

              <!-- ── 角色感知 CTA：四种形态 ── -->
              <JobFacts :job="job" />
              <JobConnections :job="job" />
              <div class="actions">
                <template v-if="!userStore.isLoggedIn">
                  <el-button type="warning" size="large" round @click="goLogin">
                    登录 / 注册后投递
                  </el-button>
                </template>

                <template v-else-if="userStore.roleKey === 'STUDENT'">
                  <el-button
                    v-if="myApplicationId"
                    size="large"
                    round
                    :icon="Check"
                    @click="goMyApplications"
                  >
                    已投递 · 查看进度
                  </el-button>
                  <template v-else>
                    <el-select
                      v-if="resumes.length > 1"
                      v-model="resumeId"
                      class="resume-pick"
                      placeholder="默认简历"
                      aria-label="选择投递简历"
                    >
                      <el-option
                        v-for="resume in resumes"
                        :key="resume.id"
                        :label="resume.isDefault ? `${resume.title || '未命名简历'}（默认）` : (resume.title || '未命名简历')"
                        :value="resume.id!"
                      />
                    </el-select>
                    <el-button size="large" round plain @click="compareFit">先对照简历</el-button>
                    <el-button
                      type="warning"
                      size="large"
                      round
                      :loading="applying"
                      @click="apply"
                    >
                      立即投递
                    </el-button>
                  </template>
                </template>

                <el-tag v-else size="large" type="info" effect="plain" round>{{ roleTip }}</el-tag>
              </div>
            </el-card>

            <el-card v-if="fitOpen" class="block" shadow="never">
              <template #header>
                <div class="block-title">
                  <span>投前对照</span>
                  <el-button v-if="fitRunning" link @click="stopFit">停止</el-button>
                </div>
              </template>
              <p class="text">只对照这份职位，不打匹配分。{{ fitRunning ? '正在生成…' : '' }}</p>
              <p v-if="fitError" class="text">{{ fitError }}</p>
              <p v-else class="text pre">{{ fitText || '正在读取你的简历和这份职位…' }}</p>
            </el-card>

            <el-card class="block" shadow="never">
              <template #header>
                <h3 class="block-title"><el-icon><Briefcase /></el-icon>职位描述</h3>
              </template>
              <p class="text">{{ job.description }}</p>
            </el-card>

            <el-card class="block" shadow="never">
              <template #header>
                <h3 class="block-title"><el-icon><Check /></el-icon>任职要求</h3>
              </template>
              <p class="text">{{ job.requirement }}</p>
            </el-card>

            <el-card v-if="job.rejectReason" class="block" shadow="never">
              <el-alert
                :title="`该职位审核意见：${job.rejectReason}`"
                type="warning"
                :closable="false"
              />
            </el-card>
          </div>

          <!-- ══════ 右侧信息栏 ══════ -->
          <aside class="side">
            <el-card class="side-card" shadow="never">
              <h3 class="side-title">企业信息</h3>
              <div class="company-row">
                <div class="avatar">{{ (job.companyName || '企').charAt(0) }}</div>
                <div class="c-body">
                  <b>{{ job.companyName || '未知企业' }}</b>
                  <span>企业已通过平台资质审核</span>
                </div>
              </div>
              <el-divider />
              <ul class="facts">
                <li>
                  <span class="k"><el-icon><Coin /></el-icon>薪资范围</span>
                  <b class="v accent">{{ formatSalary(job.salary) }}</b>
                </li>
                <li>
                  <span class="k"><el-icon><School /></el-icon>专业要求</span>
                  <b class="v">{{ job.major || '专业不限' }}</b>
                </li>
                <li>
                  <span class="k"><el-icon><Calendar /></el-icon>最近更新</span>
                  <b class="v">{{ formatDate(job.updateTime) }}</b>
                </li>
                <li>
                  <span class="k"><el-icon><Location /></el-icon>职位编号</span>
                  <b class="v">#{{ job.id }}</b>
                </li>
              </ul>
            </el-card>

            <el-card class="side-card" shadow="never">
              <h3 class="side-title">投递须知</h3>
              <ul class="tips">
                <li>每日最多投递 10 个职位</li>
                <li>撤回投递后该职位进入 7 天冷却期</li>
                <li>面试流程为初试 → 复试 → 终面，最多三轮</li>
                <li>收到面试邀约请在 3 天内确认，超时自动失效</li>
                <li>Offer 同样需在 3 天内确认</li>
              </ul>
            </el-card>
          </aside>
        </div>

        <!-- ══════ 相似职位 ══════ -->
        <section v-if="similar.length" class="similar">
          <h2 class="sec-title">相似职位推荐</h2>
          <el-row :gutter="16">
            <el-col v-for="j in similar" :key="j.id" :xs="24" :sm="12" :md="8" class="col">
              <JobCard :job="j" :link-to="`${detailBase}/${j.id}`" :search-to="detailBase" />
            </el-col>
          </el-row>
        </section>
      </template>
    </div>
  </div>
</template>

<style scoped lang="scss">
.wrap {
  max-width: 1080px;
  margin: 0 auto;
  padding: 18px 16px 72px;
}

.back {
  margin-bottom: 12px;
  color: $text-secondary;
}

.skeleton {
  @include card;
  padding: 24px;
}

.layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 316px;
  gap: 18px;
  align-items: start;
}

/* ══════ 头卡 ══════ */
.hero-card {
  @include card;
  overflow: hidden;
  position: relative;
  background: radial-gradient(ellipse at 100% 100%, #254166, var(--career-night) 76%);
  border: 0;
  border-radius: 14px;

  &::before {
    content: '';
    position: absolute;
    inset: 0 0 auto 0;
    height: 4px;
    background: var(--career-highlight);
  }

  :deep(.el-card__body) {
    padding: 26px 26px 22px;
  }
}

h1 {
  font-size: clamp(24px, 3vw, 40px);
  font-weight: 700;
  color: #f7f9fc;
  line-height: 1.35;
}

.meta {
  margin-top: 14px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px 20px;
  font-size: 13.5px;
  color: #d1dbea;
}

.salary {
  font-size: 22px;
  font-weight: 700;
  color: var(--career-highlight);
}

.meta-item {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.chips {
  margin-top: 16px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.resume-pick {
  width: 220px;
  margin-right: 10px;
}

.actions {
  margin-top: 22px;
  padding-top: 20px;
  border-top: 1px solid #ffffff35;

  :deep(.el-button) {
    min-width: 168px;
    font-weight: 600;
  }

  :deep(.el-button--primary:not(.is-plain):not(.is-disabled)) {
    color: var(--career-on-highlight);
    border-color: var(--career-highlight);
    background: var(--career-highlight);
  }
}

/* ══════ 正文块 ══════ */
.block {
  @include card;
  margin-top: 16px;

  :deep(.el-card__header) {
    padding: 14px 22px;
    border-bottom: 1px solid $border-light;
  }

  :deep(.el-card__body) {
    padding: 20px 22px;
  }
}

.block-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 15px;
  font-weight: 600;
  color: $ink;
}

.pre {
  white-space: pre-wrap;
}

.text {
  white-space: pre-wrap;
  line-height: 2;
  color: $text-secondary;
  font-size: 14px;
}

/* ══════ 侧栏 ══════ */
.side {
  position: sticky;
  top: 78px;
  display: grid;
  gap: 16px;
}

.side-card {
  @include card;

  :deep(.el-card__body) {
    padding: 20px;
  }

  :deep(.el-divider) {
    margin: 16px 0;
  }
}

.side-title {
  font-size: 14px;
  font-weight: 600;
  color: $ink;
  margin-bottom: 14px;
}

.company-row {
  display: flex;
  align-items: center;
  gap: 12px;
}

.avatar {
  width: 44px;
  height: 44px;
  border-radius: $radius-sm;
  display: grid;
  place-items: center;
  font-size: 19px;
  font-weight: 700;
  color: #fff;
  background: linear-gradient(135deg, $primary, $accent);
  flex-shrink: 0;
}

.c-body {
  min-width: 0;

  b {
    display: block;
    font-size: 14px;
    color: $ink;
    @include ellipsis;
  }

  span {
    font-size: 12px;
    color: $text-muted;
  }
}

.facts {
  list-style: none;
  display: grid;
  gap: 12px;

  li {
    @include flex-between;
    gap: 10px;
    font-size: 13px;
  }

  .k {
    display: inline-flex;
    align-items: center;
    gap: 5px;
    color: $text-secondary;
    flex-shrink: 0;
  }

  .v {
    color: $ink;
    font-weight: 600;
    text-align: right;
    min-width: 0;
    @include ellipsis;

    &.accent {
      color: $accent;
    }
  }
}

.tips {
  list-style: none;
  display: grid;
  gap: 9px;
  font-size: 12.5px;
  line-height: 1.7;
  color: $text-secondary;

  li {
    position: relative;
    padding-left: 14px;

    &::before {
      content: '';
      position: absolute;
      left: 0;
      top: 8px;
      width: 5px;
      height: 5px;
      border-radius: 50%;
      background: $accent;
    }
  }
}

/* ══════ 相似职位 ══════ */
.similar {
  margin-top: 34px;
}

.sec-title {
  font-size: 17px;
  font-weight: 600;
  color: $ink;
  margin-bottom: 16px;
}

.col {
  margin-bottom: 16px;
}

@media (max-width: $bp-lg) {
  .layout {
    grid-template-columns: minmax(0, 1fr);
  }

  .side {
    position: static;
  }
}

@media (max-width: $bp-md) {
  h1 {
    font-size: 20px;
  }

  .salary {
    font-size: 19px;
  }

  .actions :deep(.el-button) {
    width: 100%;
  }
}
</style>
