<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  CircleCheck,
  CircleClose,
  Clock,
  Document,
  UploadFilled,
  Warning,
} from '@element-plus/icons-vue'
import StatusTag from '@/components/StatusTag.vue'
import CompanyLicensePreview from '@/components/CompanyLicensePreview.vue'
import { companyApi, type CompanyQuality, type CompanyVO } from '@/api/company'
import { jobsApi } from '@/api/job'
import { applicationsApi } from '@/api/application'
import { useNotificationStore } from '@/stores/notification'

/**
 * 企业工作台
 *
 * 🎤 答辩可讲：本页是**企业资质状态机的入口**——
 *   PENDING  → 提示等待，并说明"通过后才能发布职位"
 *   APPROVED → 绿色横幅放行，展示经营数据
 *   REJECTED → 展示驳回理由 + 引导「修改资料 → 重提审核」两步闭环
 * 这个状态机直接决定企业能不能发职位，所以放在工作台最显眼处，
 * 而不是藏在"设置"里让用户自己找。
 *
 * ⚠️ 统计口径诚实标注：这里的数字由**企业视角接口在前端聚合**，
 *    受 pageSize 上限 100 约束，属于"最近 100 条"的下限估计；
 *    管理端看板用的是后端聚合接口（全量权威口径）。两者有意分级，
 *    页面上也把这件事写清楚，而不是假装精确。
 */
const router = useRouter()
const notifStore = useNotificationStore()

const loading = ref(true)
const company = ref<CompanyVO | null>(null)
const quality = ref<CompanyQuality | null>(null)

const stat = reactive({
  jobsApproved: 0,
  jobsPending: 0,
  jobsRejected: 0,
  apps: 0,
  interviewing: 0,
  offerPending: 0,
  truncated: false,
})

/** 资质横幅的样式与文案（按审核状态三元映射） */
const auditBanner = computed(() => {
  const status = company.value?.auditStatus
  if (status === 'APPROVED') {
    return {
      tone: 'approved',
      icon: CircleCheck,
      title: '资质审核通过',
      desc: '可以正常发布职位、查看候选人简历',
    }
  }
  if (status === 'PENDING') {
    return {
      tone: 'pending',
      icon: Clock,
      title: company.value?.licenseUrl ? '资质审核中' : '待补充营业执照',
      desc: company.value?.licenseUrl
        ? '管理员审核通过后即可发布职位和校招活动。'
        : '先上传营业执照，保存后等待管理员审核。',
    }
  }
  return {
    tone: 'rejected',
    icon: Warning,
    title: '资质审核未通过',
    desc: company.value?.rejectReason
      ? `驳回理由：${company.value.rejectReason}`
      : '驳回理由未填写，可修改资料后重新提交',
  }
})

const statCards = computed(() => [
  { key: 'jobs', label: '在招职位', value: stat.jobsApproved, icon: '📋', to: '/enterprise/jobs' },
  { key: 'apps', label: '收到投递', value: stat.apps, icon: '📥', to: '/enterprise/candidates' },
  { key: 'interviewing', label: '面试中', value: stat.interviewing, icon: '💼', to: '/enterprise/interviews' },
  { key: 'offer', label: '待学生确认', value: stat.offerPending, icon: '🎉', to: '/enterprise/offers' },
])

async function load() {
  loading.value = true
  try {
    const [me, jobs, apps, qualityRes] = await Promise.allSettled([
      companyApi.me(),
      jobsApi.myJobs({ pageNum: 1, pageSize: 100 }),
      applicationsApi.companyList({ pageNum: 1, pageSize: 100 }),
      companyApi.quality(),
    ])

    if (me.status === 'fulfilled') company.value = me.value
    if (qualityRes.status === 'fulfilled') quality.value = qualityRes.value

    if (jobs.status === 'fulfilled') {
      stat.jobsApproved = stat.jobsPending = stat.jobsRejected = 0
      for (const j of jobs.value.list) {
        if (j.auditStatus === 'APPROVED' && j.recruiting !== false) stat.jobsApproved++
        else if (j.auditStatus === 'PENDING') stat.jobsPending++
        else if (j.auditStatus === 'REJECTED') stat.jobsRejected++
      }
    }

    if (apps.status === 'fulfilled') {
      stat.apps = apps.value.total
      stat.truncated = apps.value.total > apps.value.list.length
      stat.interviewing = apps.value.list.filter((a) => a.status === 'INTERVIEWING').length
      stat.offerPending = apps.value.list.filter((a) => a.status === 'OFFER_PENDING').length
    }
  } finally {
    loading.value = false
  }
}

/* ─────────── 驳回 → 修改资料 → 重提审核（两步闭环）─────────── */
const auditVisible = ref(false)
const auditSaving = ref(false)
const licensing = ref(false)
const licenseDraft = ref<File | null>(null)
let auditSession = 0
const auditForm = reactive({ id: 0, companyName: '', licenseUrl: '', industry: '', introduction: '', workplace: '', perks: '' })

function openResubmit() {
  if (!company.value) return
  auditSession++
  licenseDraft.value = null
  auditForm.id = company.value.id
  auditForm.companyName = company.value.companyName
  auditForm.licenseUrl = company.value.licenseUrl ?? ''
  auditForm.industry = company.value.industry ?? ''
  auditForm.introduction = company.value.introduction ?? ''
  auditForm.workplace = company.value.workplace ?? ''
  auditForm.perks = company.value.perks ?? ''
  auditVisible.value = true
}

/** 营业执照：允许 pdf / jpg / jpeg / png / webp（与后端修复后的校验一致） */
const LICENSE_EXT = ['.pdf', '.jpg', '.jpeg', '.png', '.webp']

function handleLicenseUpload(options: { file: File }) {
  if (licensing.value) return
  const file = options.file
  const lower = file.name.toLowerCase()
  if (!LICENSE_EXT.some((ext) => lower.endsWith(ext))) {
    ElMessage.error('仅支持 PDF、JPG、PNG、WEBP 格式')
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.error('文件不能超过 5MB')
    return
  }
  licensing.value = true
  const session = auditSession
  companyApi
    .uploadLicense(file)
    .then((res) => {
      if (!auditVisible.value || session !== auditSession) return
      auditForm.licenseUrl = res.url
      licenseDraft.value = file
      ElMessage.success('营业执照已上传')
    })
    .catch(() => {
      /* request 层已提示 */
    })
    .finally(() => {
      licensing.value = false
    })
}

async function submitResubmit() {
  if (licensing.value || auditSaving.value) return
  if (!auditForm.companyName.trim()) {
    ElMessage.warning('请填写企业名称')
    return
  }
  const rejected = company.value?.auditStatus === 'REJECTED'
  const pending = company.value?.auditStatus === 'PENDING'
  if (pending && !auditForm.licenseUrl) {
    ElMessage.warning('请先上传营业执照')
    return
  }
  auditSaving.value = true
  try {
    await companyApi.update(auditForm.id, {
      companyName: auditForm.companyName.trim(),
      industry: auditForm.industry.trim(),
      introduction: auditForm.introduction.trim(),
      workplace: auditForm.workplace.trim(),
      perks: auditForm.perks.trim(),
      licenseUrl: auditForm.licenseUrl || undefined,
    })
    if (rejected) await companyApi.resubmit(auditForm.id)
    ElMessage.success(rejected ? '已重新提交审核，请等待管理员处理'
      : pending ? '营业执照已提交审核' : '资料已保存。名称或执照有变化时会重新进入审核')
    auditVisible.value = false
    await load()
  } catch {
    /* request 层已提示 */
  } finally {
    auditSaving.value = false
  }
}

async function goPublish() {
  if (company.value?.auditStatus !== 'APPROVED') {
    try {
      await ElMessageBox.alert(
        '当前资质未通过审核，暂不能发布职位。请先完成资质审核。',
        '暂时无法发布职位',
        { type: 'warning', confirmButtonText: '知道了' },
      )
    } catch {
      /* 忽略 */
    }
    return
  }
  router.push('/enterprise/jobs/edit')
}

/** 待办：待审核 / 被驳回的职位值得提醒 */
const jobTodo = computed(() => {
  const parts: string[] = []
  if (stat.jobsPending) parts.push(`${stat.jobsPending} 个审核中`)
  if (stat.jobsRejected) parts.push(`${stat.jobsRejected} 个被驳回`)
  return parts.join(' · ')
})

onMounted(() => {
  notifStore.refresh()
  notifStore.listen()
  load()
})
</script>

<template>
  <div v-loading="loading" class="ent-dashboard">
    <!-- 资质状态横幅 -->
    <section v-if="company" class="audit" :class="auditBanner.tone">
      <div class="audit-main">
        <el-icon class="audit-icon"><component :is="auditBanner.icon" /></el-icon>
        <div class="audit-text">
          <b>{{ auditBanner.title }}</b>
          <span>{{ company.companyName }}</span>
          <p class="audit-desc">{{ auditBanner.desc }}</p>
        </div>
      </div>
      <div class="audit-actions">
        <el-button v-if="company.auditStatus === 'APPROVED'" round @click="router.push('/companies/' + company.id)">企业主页</el-button>
        <CompanyLicensePreview v-if="company.licenseUrl" :company-id="company.id" />
        <el-button
          v-if="company.auditStatus === 'REJECTED'"
          type="warning"
          round
          @click="openResubmit"
        >
          修改资料并重提审核
        </el-button>
        <el-button
          v-else-if="company.auditStatus === 'APPROVED'"
          round
          @click="openResubmit"
        >
          修改资料
        </el-button>
        <el-button
          v-else-if="company.auditStatus === 'PENDING' && !company.licenseUrl"
          type="primary"
          round
          @click="openResubmit"
        >
          上传营业执照
        </el-button>
      </div>
    </section>

    <!-- 统计卡 -->
    <el-row :gutter="16" class="mt">
      <el-col v-for="c in statCards" :key="c.key" :xs="12" :sm="6">
        <el-card class="stat-card" shadow="hover" @click="router.push(c.to)">
          <span class="stat-icon">{{ c.icon }}</span>
          <div class="stat-body">
            <b>{{ c.value }}</b>
            <span>{{ c.label }}</span>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <el-row :gutter="16" class="mt">
      <!-- 快捷入口 -->
      <el-col :md="14" :xs="24">
        <el-card shadow="never" class="panel">
          <template #header><b>🚀 快捷入口</b></template>
          <div class="quick">
            <el-button type="primary" @click="goPublish">＋ 发布职位</el-button>
            <el-button @click="router.push('/enterprise/jobs')">
              管理职位<template v-if="jobTodo">（{{ jobTodo }}）</template>
            </el-button>
            <el-button @click="router.push('/enterprise/candidates')">候选人管理</el-button>
            <el-button type="success" plain @click="router.push('/enterprise/interviews')">
              面试管理
            </el-button>
          </div>

          <el-divider />

          <div v-if="quality" class="quality">
            <b>简历质量</b>
            <p v-if="!quality.dataSufficient">{{ quality.hint }}</p>
            <template v-else>
              <p>收到 {{ quality.received }} 份，其中 {{ quality.notViewed }} 份还没查看，{{ quality.majorMismatch }} 份专业不符。</p>
              <p v-for="job in quality.jobs.slice(0, 3)" :key="job.jobId">
                {{ job.title }}：{{ job.received }} 份 · 未查看 {{ job.notViewed }} · 专业不符 {{ job.majorMismatch }}
                <el-button link type="primary" @click="router.push(`/enterprise/jobs/edit/${job.jobId}`)">按数据改描述</el-button>
              </p>
            </template>
          </div>

          <div class="data-note">
            <el-icon><Document /></el-icon>
            <span>
              统计口径：由企业视角接口在<b>前端聚合最近 100 条</b>得出，属于下限估计
              <template v-if="stat.truncated">（当前已达 100 条上限，实际可能更多）</template>；
              全量权威口径见管理端数据看板。
            </span>
          </div>
        </el-card>
      </el-col>

      <!-- 流程提示 -->
      <el-col :md="10" :xs="24">
        <el-card shadow="never" class="panel">
          <template #header><b>📌 招聘流程提示</b></template>
          <ul class="tips">
            <li>新发布或修改的职位都会**重新进入待审核**，审核期间学生端不可见</li>
            <li>面试固定三轮：初试 → 复试 → 终面，通过后自动推进下一轮</li>
            <li>终面通过即自动发出 Offer，学生需在 <b>3 天内</b>确认</li>
            <li>邀约需学生在 3 天内确认，超时自动失效</li>
            <li>学生确认/拒绝 Offer 时你会收到实时通知（右上角铃铛）</li>
          </ul>
        </el-card>
      </el-col>
    </el-row>

    <!-- 重提审核对话框 -->
    <el-dialog
      v-model="auditVisible"
      :title="company?.auditStatus === 'REJECTED' ? '修改企业资料并重提审核' : '修改企业资料'"
      width="520px"
      align-center
    >
      <el-alert
        v-if="company?.rejectReason"
        type="warning"
        :closable="false"
        show-icon
        class="mb16"
        :title="`上次驳回理由：${company.rejectReason}`"
      />

      <el-form label-width="92px">
        <el-form-item label="企业名称" required>
          <el-input v-model="auditForm.companyName" maxlength="100" show-word-limit />
        </el-form-item>

        <el-form-item label="所属行业"><el-input v-model="auditForm.industry" maxlength="50" placeholder="如：互联网" /></el-form-item>
        <el-form-item label="企业介绍">
          <el-input v-model="auditForm.introduction" type="textarea" :rows="4" maxlength="1200" show-word-limit placeholder="主营业务、团队特点和成长机会" />
        </el-form-item>
        <el-form-item label="工作环境">
          <el-input v-model="auditForm.workplace" type="textarea" :rows="2" maxlength="500" placeholder="办公地点、团队氛围和工作安排" />
        </el-form-item>
        <el-form-item label="福利待遇">
          <el-input v-model="auditForm.perks" type="textarea" :rows="2" maxlength="300" placeholder="企业提供的福利与培训" />
        </el-form-item>
        <el-form-item label="营业执照">
          <div class="license-upload">
            <el-upload
              accept=".pdf,.jpg,.jpeg,.png,.webp"
              :show-file-list="false"
              :http-request="handleLicenseUpload as any"
              :disabled="licensing"
            >
              <el-button size="small" type="primary" plain :icon="UploadFilled" :loading="licensing">
                {{ auditForm.licenseUrl ? '重新上传' : '上传文件' }}
              </el-button>
            </el-upload>
            <span class="hint">支持 PDF / JPG / PNG / WEBP，≤5MB</span>
          </div>
          <CompanyLicensePreview
            v-if="auditForm.licenseUrl"
            :company-id="auditForm.id"
            :draft="licenseDraft"
          />
        </el-form-item>
      </el-form>

      <el-alert
        type="info"
        :closable="false"
        :show-icon="false"
        :title="company?.auditStatus === 'REJECTED'
          ? '提交后状态将回到「审核中」，管理员重新审核通过后方可发布职位。'
          : '只改名称或营业执照才会重新进入审核；内容没变不会影响当前资质。'"
      />

      <template #footer>
        <el-button @click="auditVisible = false">取消</el-button>
        <el-button type="primary" :loading="auditSaving" @click="submitResubmit">
          {{ company?.auditStatus === 'REJECTED' ? '保存并重提审核' : company?.auditStatus === 'PENDING' ? '提交审核' : '保存资料' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped lang="scss">
/* 资质横幅 */
.audit {
  @include flex-between;
  gap: 18px;
  flex-wrap: wrap;
  padding: 18px 22px;
  border-radius: $radius;
  border: 1px solid $border;
  background: #fff;

  &.approved {
    border-left: 4px solid $accent;
    background: linear-gradient(100deg, rgba($status-green, 0.08), #fff 55%);
  }

  &.pending {
    border-left: 4px solid $warning;
    background: linear-gradient(100deg, rgba($warning, 0.08), #fff 55%);
  }

  &.rejected {
    border-left: 4px solid $status-red;
    background: linear-gradient(100deg, rgba($status-red, 0.08), #fff 55%);
  }
}

.audit-main {
  display: flex;
  gap: 14px;
  align-items: flex-start;
  min-width: 0;
}

.audit-icon {
  font-size: 26px;
  flex-shrink: 0;
  margin-top: 2px;
}

.approved .audit-icon {
  color: $accent;
}
.pending .audit-icon {
  color: $warning;
}
.rejected .audit-icon {
  color: $status-red;
}

.audit-text {
  min-width: 0;

  b {
    font-size: 16px;
    color: $ink;
    margin-right: 10px;
  }

  span {
    font-size: 13.5px;
    color: $text-secondary;
  }
}

.audit-desc {
  margin-top: 6px;
  font-size: 13px;
  color: $text-secondary;
  line-height: 1.7;
}

.audit-actions {
  display: flex;
  flex-wrap: wrap;
  max-width: 100%;
  align-items: center;
  gap: 12px;
  flex-shrink: 0;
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
    border-color: $accent;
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
    color: $accent;
    font-variant-numeric: tabular-nums;
  }

  span {
    font-size: 12px;
    color: $text-secondary;
  }
}

/* 面板 */
.panel {
  @include card;

  :deep(.el-card__header) {
    padding: 14px 18px;
    border-bottom: 1px solid $border-light;

    b {
      font-size: 14.5px;
      color: $ink;
    }
  }

  :deep(.el-card__body) {
    padding: 18px;
  }

  :deep(.el-divider) {
    margin: 18px 0;
  }
}

.quick {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.quality {
  margin: 4px 0 14px;
  padding: 10px 12px;
  background: $bg-page;
  border-radius: 8px;
  font-size: 13px;

  p {
    margin: 6px 0 0;
    color: $text-muted;
  }
}

.data-note {
  display: flex;
  gap: 8px;
  align-items: flex-start;
  font-size: 12.5px;
  line-height: 1.75;
  color: $text-muted;

  b {
    color: $text-secondary;
  }
}

.tips {
  list-style: none;
  display: grid;
  gap: 10px;
  font-size: 12.5px;
  line-height: 1.75;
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

    b {
      color: $warning;
    }
  }
}

/* 对话框 */
.mb16 {
  margin-bottom: 16px;
}

.license-upload {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.hint {
  font-size: 12px;
  color: $text-muted;
}

@media (max-width: $bp-md) {
  .audit {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
