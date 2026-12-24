<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import JobTagList from '@/components/JobTagList.vue'
import { showConfirmDialog, showSuccessToast, showToast } from 'vant'
import { jobsApi, type JobVO } from '@/api/job'
import { applicationsApi } from '@/api/application'
import { aiStream } from '@/api/ai'
import { resumesApi, type ResumeVO } from '@/api/resume'
import { useUserStore } from '@/stores/user'
import { formatDate, formatSalary } from '@/utils/format'

/**
 * H5 职位详情
 *
 * 🎤 答辩可讲：角色感知 CTA 与 PC 的 `JobDetail.vue` **逻辑完全同构**——
 *   游客→登录、学生→投递（已投则跳"我的"）、企业/管理员→无需投递。
 *   区别只在渲染：PC 是「卡片 + 侧栏」，H5 是「导航栏 + 底栏固定 CTA」。
 *   两个文件对比可见：`onMounted` 里那段取数与判定代码几乎逐字相同。
 *
 * ⚠️ 投递前置与 PC 端一致：`GET /resumes/me` 只读不建，
 *   所以先 `resumesApi.ensureExists()` 把简历行建出来再投，
 *   否则后端 400「请先创建简历再投递」。
 */
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const job = ref<JobVO | null>(null)
const loading = ref(true)
const notFound = ref(false)
const applying = ref(false)
const resumes = ref<ResumeVO[]>([])
const resumeId = ref<number>()
const showResumePicker = ref(false)
const myApplicationId = ref<number | null>(null)

const jobId = computed(() => Number(route.params.id))

const roleTip = computed(() => {
  if (!userStore.roleKey) return ''
  return userStore.roleKey === 'STUDENT' ? '' : '当前账号无需投递'
})

onMounted(async () => {
  try {
    job.value = await jobsApi.detail(jobId.value)
    if (userStore.roleKey === 'STUDENT') {
      await loadMyApplication()
      resumes.value = await resumesApi.list().catch(() => [])
      resumeId.value = resumes.value.find((resume) => resume.isDefault)?.id ?? resumes.value[0]?.id
    }
  } catch {
    notFound.value = true
  } finally {
    loading.value = false
  }
})

async function loadMyApplication() {
  try {
    const res = await applicationsApi.list({ pageNum: 1, pageSize: 100 })
    const active = res.list.find(
      (a) => a.jobId === jobId.value && !['REJECTED', 'WITHDRAWN', 'EXPIRED'].includes(a.status),
    )
    myApplicationId.value = active?.id ?? null
  } catch {
    /* 非关键路径 */
  }
}

async function apply() {
  if (!job.value) return
  try {
    await showConfirmDialog({
      title: '确认投递',
      message: `投递「${job.value.title}」？\n投递后企业可查看你的简历。`,
      confirmButtonText: '确认投递',
    })
  } catch {
    return // 用户取消
  }

  applying.value = true
  try {
    const resume = await resumesApi.ensureExists()
    const selected = resumes.value.find((item) => item.id === resumeId.value) ?? resume
    if (!resumesApi.isReady(selected)) {
      showToast('简历还是空的，请先补充一项内容再投递')
      await router.push('/m/resume')
      return
    }
    await applicationsApi.apply(job.value.id, resumeId.value)
    showSuccessToast('投递成功')
    await loadMyApplication()
  } catch {
    /* request 层已按设备弹出 Vant Toast（含 1001 限额 / 1002 冷却 / 1004 重复） */
  } finally {
    applying.value = false
  }
}

function onPickResume(payload: { selectedValues?: number[] }) {
  const picked = payload.selectedValues?.[0]
  if (picked) resumeId.value = picked
  showResumePicker.value = false
}

function goApplications() {
  router.push('/m/applications')
}

function goLogin() {
  router.push({ path: '/m/login', query: { redirect: route.fullPath } })
}

const fitOpen = ref(false)
const fitRunning = ref(false)
const fitText = ref('')
const fitError = ref('')

function compareFit() {
  if (!job.value) return
  fitOpen.value = true
  fitRunning.value = true
  fitText.value = ''
  fitError.value = ''
  aiStream('/ai/job-fit', { jobId: job.value.id, resumeId: resumeId.value }, {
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
  })
}
</script>

<template>
  <div class="m-detail">
    <van-nav-bar title="职位详情" left-arrow fixed placeholder @click-left="router.back()" />

    <van-loading v-if="loading" class="loading">加载中…</van-loading>

    <van-empty v-else-if="notFound" description="职位暂不可用，可能已下架、截止或招满">
      <van-button round type="primary" size="small" @click="router.push('/m/jobs')">
        看看其他职位
      </van-button>
    </van-empty>

    <template v-else-if="job">
      <!-- 职位头 -->
      <div class="head">
        <h1>{{ job.title }}</h1>
        <div class="salary">{{ formatSalary(job.salary) }}</div>
        <div class="meta">
          <span>🏢 {{ job.companyName || '未知企业' }}</span>
          <span v-if="job.major">📘 {{ job.major }}</span>
        </div>
        <div class="tags">
          <van-tag type="success" size="medium">审核通过</van-tag>
          <van-tag plain type="primary" size="medium">校招</van-tag>
          <JobTagList :job="job" search-to="/m/jobs" />
        </div>
        <JobFacts :job="job" />
        <JobConnections :job="job" mobile />
      </div>

      <!-- 职位描述 -->
      <div class="block">
        <h3>📋 职位描述</h3>
        <p>{{ job.description || '企业未填写' }}</p>
      </div>

      <!-- 任职要求 -->
      <div class="block">
        <h3>✅ 任职要求</h3>
        <p>{{ job.requirement || '企业未填写' }}</p>
      </div>

      <!-- 投递须知 -->
      <div class="block">
        <h3>💡 投递须知</h3>
        <ul class="tips">
          <li>每日最多投递 10 个职位</li>
          <li>撤回后该职位进入 7 天冷却期</li>
          <li>面试为初试 → 复试 → 终面，最多三轮</li>
          <li>收到面试邀约请在 3 天内确认</li>
        </ul>
      </div>

      <div v-if="fitOpen" class="block">
        <h3>投前对照</h3>
        <p class="tips">只对照这份职位，不打匹配分。</p>
        <p>{{ fitError || fitText || (fitRunning ? '正在生成…' : '') }}</p>
      </div>

      <div class="block">
        <h3>🕐 职位信息</h3>
        <van-cell-group :border="false">
          <van-cell title="职位编号" :value="`#${job.id}`" />
          <van-cell title="发布时间" :value="formatDate(job.createTime, true)" />
          <van-cell title="最近更新" :value="formatDate(job.updateTime, true)" />
        </van-cell-group>
      </div>

      <!-- 底部固定 CTA -->
      <div class="cta-bar">
        <template v-if="!userStore.isLoggedIn">
          <van-button type="primary" round block @click="goLogin">登录 / 注册后投递</van-button>
        </template>
        <template v-else-if="userStore.roleKey === 'STUDENT'">
          <van-button v-if="myApplicationId" round block @click="goApplications">
            已投递 · 查看进度
          </van-button>
          <template v-else>
            <van-field
              v-if="resumes.length > 1"
              label="投递简历"
              readonly
              is-link
              :model-value="resumes.find((resume) => resume.id === resumeId)?.title || '默认简历'"
              @click="showResumePicker = true"
            />
            <div class="cta-actions">
              <van-button round block plain @click="compareFit">先对照简历</van-button>
              <van-button type="primary" round block :loading="applying" @click="apply">
                立即投递
              </van-button>
            </div>
          </template>
        </template>
        <template v-else>
          <van-button round block disabled>{{ roleTip }}</van-button>
        </template>
      </div>
      <van-popup v-model:show="showResumePicker" position="bottom" round>
        <van-picker
          title="选择投递简历"
          :columns="resumes.map((resume) => ({ text: resume.title || '未命名简历', value: resume.id }))"
          @confirm="onPickResume"
          @cancel="showResumePicker = false"
        />
      </van-popup>
    </template>
  </div>
</template>

<style scoped lang="scss">
.m-detail {
  min-height: 100vh;
  background: var(--career-paper);
  padding-bottom: 114px;
}

.loading {
  padding: 40px 0;
  text-align: center;
}

/* 职位头 */
.head {
  padding: 18px 16px 16px;
  background: linear-gradient(125deg, var(--career-night), #233e61);

  h1 {
    font-size: 24px;
    line-height: 1.4;
    color: #fff;
  }
}

.salary {
  margin-top: 10px;
  font-size: 21px;
  font-weight: 700;
  color: var(--career-highlight);
}

.meta {
  margin-top: 10px;
  display: flex;
  flex-direction: column;
  gap: 5px;
  font-size: 12.5px;
  color: #d2dcee;
}

.tags {
  margin-top: 12px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

/* 内容块 */
.block {
  margin-top: 10px;
  padding: 14px 16px;
  background: #fff;

  h3 {
    font-size: 14.5px;
    color: $ink;
    margin-bottom: 10px;
  }

  p {
    font-size: 14px;
    line-height: 1.95;
    color: $text-secondary;
    white-space: pre-wrap;
  }

  :deep(.van-cell) {
    padding-left: 0;
    padding-right: 0;
    font-size: 13.5px;
  }

  :deep(.van-cell__value) {
    color: $text-secondary;
  }
}

.tips {
  list-style: none;
  display: grid;
  gap: 9px;
  font-size: 13px;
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

/* 底部 CTA */
.cta-bar {
  position: fixed;
  left: 0;
  right: 0;
  bottom: calc(var(--van-tabbar-height, 50px) + env(safe-area-inset-bottom, 0px));
  padding: 8px 16px;
  background: #fff;
  border-top: 1px solid $border-light;
  box-shadow: 0 -2px 10px rgba(15, 23, 42, 0.05);
  z-index: 8;
}

.cta-actions { display: grid; grid-template-columns: 1fr 1fr; gap: 9px; }
</style>
