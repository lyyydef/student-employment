<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft, MagicStick, Promotion, Refresh } from '@element-plus/icons-vue'
import { jobsApi, jobTypes, type JobConditions } from '@/api/job'
import { companyApi, type CompanyQuality } from '@/api/company'
import InterviewQuestionDialog from '@/components/InterviewQuestionDialog.vue'
import { aiStream } from '@/api/ai'
import { useUserStore } from '@/stores/user'

/**
 * 职位编辑（新建 / 编辑二合一）+ ✨ AI 生成 JD
 *
 * 🎤 答辩可讲（本批次核心）：**流式双标记解析**
 *   AI 输出被约束成固定格式：【职位描述】…【任职要求】…
 *   前端在增量流里做"累积 → 全量重切分"：
 *     每次 onDelta 把片段追加到 rawBuf，然后用 indexOf 找两个标记，
 *     把 [标记1, 标记2) 之间的文本填进"职位描述"，[标记2, 末尾) 填进"任职要求"。
 *   这样**两个文本域在生成过程中就逐字实时填充**，而不是等生成完再一次性塞进去。
 *   为什么用"累积后全量重切分"而不是"按增量片段拼接"？
 *   因为标记本身可能被 TCP 分片切成 "【职位" + "描述】" 两段——
 *   只按片段判断会漏标记；累积后重切分天然抗乱序与分片。
 *
 * ⚠️ 契约要点：
 *   · `PUT /jobs/{id}` 会把职位**重新置为 PENDING**（JobService.update 里写死），
 *     所以编辑已发布职位等于"下架重审"，页面顶部必须明示，否则企业会以为
 *     只是改个错别字，结果职位从学生端消失了；
 *   · 发布职位要求企业资质 APPROVED（JobService.publish 里校验），
 *     未过审时前端先拦一道并给出原因，避免白填一遍表单才被 403 拒。
 */
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const jobId = computed(() => {
  const raw = route.params.id
  const n = Number(Array.isArray(raw) ? raw[0] : raw)
  return Number.isFinite(n) && n > 0 ? n : null
})
const isEdit = computed(() => jobId.value !== null)

const loading = ref(false)
const saving = ref(false)
const notFound = ref(false)
/** 企业资质是否已通过（决定能不能保存） */
const companyApproved = ref(true)
const companyAuditStatus = ref<string>('')

const form = reactive({
  title: '',
  salary: '',
  major: '',
  description: '',
  requirement: '',
})
const conditions = ref<JobConditions>({})

const quality = ref<CompanyQuality | null>(null)
const currentQuality = computed(() =>
  quality.value?.jobs.find((item) => item.jobId === jobId.value) ?? null,
)

onMounted(async () => {
  companyApi.quality().then((value) => { quality.value = value }).catch(() => {})
  loading.value = true
  try {
    // 资质校验：未过审就提前说明，别让用户填完才吃 403
    const me = await companyApi.me()
    companyAuditStatus.value = me.auditStatus
    companyApproved.value = me.auditStatus === 'APPROVED'

    if (isEdit.value) {
      const job = await jobsApi.detail(jobId.value!)
      form.title = job.title
      form.salary = job.salary ?? ''
      form.major = job.major ?? ''
      conditions.value = { ...job.conditions }
      form.description = job.description ?? ''
      form.requirement = job.requirement ?? ''
    }
  } catch {
    if (isEdit.value) notFound.value = true
  } finally {
    loading.value = false
  }
})

/* ══════════════ ✨ AI 生成 JD ══════════════ */
const aiSkills = ref('')
const aiExtra = ref('')
const aiRunning = ref(false)
const aiProvider = ref('')
const aiError = ref('')
const aiRawLength = ref(0)
let aiController: AbortController | null = null

const MARK_DESC = '【职位描述】'
const MARK_REQ = '【任职要求】'

/**
 * 流式双标记解析：从**累积后的全量文本**里切分两个小节
 *
 * 三种中间态都要正确处理：
 *  ① 只有【职位描述】出现 → 描述持续增长，要求保持空
 *  ② 两个标记都出现 → 描述截到【任职要求】之前，其余是要求
 *  ③ 标记还没出现 → 什么都不做（不要用半截文本污染用户已经手写的内容）
 */
function parseJd(raw: string) {
  const descIdx = raw.indexOf(MARK_DESC)
  if (descIdx === -1) return
  const reqIdx = raw.indexOf(MARK_REQ)
  if (reqIdx > descIdx) {
    form.description = raw.slice(descIdx + MARK_DESC.length, reqIdx).trim()
    form.requirement = raw.slice(reqIdx + MARK_REQ.length).trim()
  } else {
    form.description = raw.slice(descIdx + MARK_DESC.length).trim()
  }
}

function generateJd() {
  if (!form.title.trim()) {
    ElMessage.warning('请先填写职位名称，AI 将以此为题生成')
    return
  }
  aiRunning.value = true
  aiProvider.value = ''
  aiError.value = ''
  aiRawLength.value = 0
  form.description = ''
  form.requirement = ''
  let rawBuf = '' // ⚠️ 声明在函数内：每次生成都从零开始，避免上一轮残留串味
  aiController = new AbortController()

  aiStream(
    '/ai/job-description',
    {
      title: form.title,
      company: userStore.profile?.companyName ?? '',
      skills: aiSkills.value,
      extra: aiExtra.value,
    },
    {
      onProvider: (p) => {
        aiProvider.value = p
      },
      onDelta: (t) => {
        rawBuf += t // 🎤 先累积
        aiRawLength.value = rawBuf.length
        parseJd(rawBuf) // 🎤 再全量重切分 → 两个文本域实时填充
      },
      onDone: () => {
        aiRunning.value = false
      },
      onError: (msg) => {
        aiRunning.value = false
        aiError.value = msg
      },
    },
    aiController.signal,
  )
}

function reviseJd() {
  if (!jobId.value || !currentQuality.value) return
  aiRunning.value = true
  aiProvider.value = ''
  aiError.value = ''
  aiRawLength.value = 0
  form.description = ''
  form.requirement = ''
  let rawBuf = ''
  aiController = new AbortController()
  aiStream(
    '/ai/job-description/revise',
    { jobId: jobId.value },
    {
      onProvider: (p) => {
        aiProvider.value = p
      },
      onDelta: (t) => {
        rawBuf += t
        aiRawLength.value = rawBuf.length
        parseJd(rawBuf)
      },
      onDone: () => {
        aiRunning.value = false
      },
      onError: (msg) => {
        aiRunning.value = false
        aiError.value = msg
      },
    },
    aiController.signal,
  )
}

function stopAi() {
  aiController?.abort()
  aiRunning.value = false
}

/** 生成进度提示（无进度条，用文本长度给个感知） */
const aiHint = computed(() => {
  if (aiError.value) return aiError.value
  if (aiRunning.value) return `正在撰写…已生成 ${aiRawLength.value} 字`
  if (aiRawLength.value) return `生成完成，共 ${aiRawLength.value} 字，可手动微调`
  return '填写职位名称后点击生成'
})

/* ══════════════ 保存 ══════════════ */
async function save() {
  if (!companyApproved.value) {
    ElMessage.warning(
      companyAuditStatus.value === 'PENDING'
        ? '企业资质正在审核中，通过后才能发布职位'
        : '企业资质未通过审核，请先完成资质审核',
    )
    return
  }
  if (!form.title.trim()) {
    ElMessage.warning('请填写职位名称')
    return
  }
  if (!form.description.trim()) {
    ElMessage.warning('请填写职位描述（或使用 AI 生成）')
    return
  }
  if (!form.requirement.trim()) {
    ElMessage.warning('请填写任职要求（或使用 AI 生成）')
    return
  }

  saving.value = true
  try {
    const payload = {
      title: form.title.trim(),
      description: form.description.trim(),
      requirement: form.requirement.trim(),
      salary: form.salary.trim() || undefined,
      major: form.major.trim() || undefined,
      conditions: {
        ...conditions.value,
        jobType: conditions.value.jobType || undefined,
        deadline: conditions.value.deadline || undefined,
        internMonths: conditions.value.jobType === '实习' ? conditions.value.internMonths : undefined,
      },
    }
    if (isEdit.value) {
      await jobsApi.update(jobId.value!, payload)
      ElMessage.success('已保存，职位已重新提交管理员审核')
    } else {
      await jobsApi.create(payload)
      ElMessage.success('发布成功，等待管理员审核')
    }
    router.push('/enterprise/jobs')
  } catch {
    /* request 层已提示（含 403 资质未过审） */
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div v-loading="loading" class="job-edit">
    <div class="toolbar">
      <div class="left">
        <h2>{{ isEdit ? '编辑职位' : '发布职位' }}</h2>
        <span v-if="isEdit" class="sub">职位编号 #{{ jobId }}</span>
      </div>
      <div>
        <InterviewQuestionDialog v-if="jobId && !loading && !notFound" :job-id="jobId" />
        <el-button :icon="ArrowLeft" @click="router.push('/enterprise/jobs')">返回列表</el-button>
      </div>
    </div>

    <el-empty v-if="notFound" description="职位不存在或不属于本企业" :image-size="100">
      <el-button type="primary" plain @click="router.push('/enterprise/jobs')">返回职位管理</el-button>
    </el-empty>

    <template v-else>
      <!-- 资质未过审：先说清楚，别让用户白填 -->
      <el-alert
        v-if="!companyApproved"
        type="error"
        :closable="false"
        show-icon
        class="mb16"
        :title="
          companyAuditStatus === 'PENDING'
            ? '企业资质正在审核中，审核通过后才能发布职位'
            : '企业资质未通过审核，请先在企业工作台完成资质重提'
        "
      />

      <!-- 编辑已发布职位 = 下架重审，必须明示 -->
      <el-alert
        v-if="isEdit"
        type="warning"
        :closable="false"
        show-icon
        class="mb16"
        title="修改后职位将重新进入待审核状态，审核期间学生端不可见"
      />

      <el-row :gutter="16">
        <!-- ══════ 左：职位表单 ══════ -->
        <el-col :md="15" :xs="24">
          <el-card shadow="never" class="panel">
            <template #header><b>职位信息</b></template>

            <el-form label-width="88px" label-position="left">
              <el-form-item label="职位名称" required>
                <el-input
                  v-model="form.title"
                  maxlength="100"
                  show-word-limit
                  placeholder="如：Java 后端开发工程师"
                />
              </el-form-item>

              <el-row :gutter="12">
                <el-col :xs="24" :sm="12">
                  <el-form-item label="薪资范围">
                    <el-input v-model="form.salary" maxlength="50" placeholder="如：15k-25k" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="专业要求">
                    <el-input v-model="form.major" maxlength="50" placeholder="如：计算机相关专业" />
                  </el-form-item>
                </el-col>
              </el-row>

              <el-row :gutter="12" class="conditions-form">
                <el-col :xs="24" :sm="12">
                  <el-form-item label="工作城市">
                    <el-input v-model="conditions.city" placeholder="如：上海" maxlength="40" clearable />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="工作性质">
                    <el-select v-model="conditions.jobType" clearable placeholder="不限">
                      <el-option v-for="type in jobTypes" :key="type" :label="type" :value="type" />
                    </el-select>
                  </el-form-item>
                </el-col>
                <el-col :span="24">
                  <el-form-item label="详细地址">
                    <el-input v-model="conditions.address" maxlength="200" placeholder="工作园区、街道或远程办公" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="学历要求">
                    <el-select v-model="conditions.education" clearable placeholder="不限">
                      <el-option v-for="item in ['专科及以上','本科及以上','硕士及以上','博士']" :key="item" :value="item" />
                    </el-select>
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="毕业年份">
                    <el-input-number v-model="conditions.graduationYear" :min="2000" :max="2100" :precision="0"
                                     :controls="false" placeholder="不限" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="招聘人数">
                    <el-input-number v-model="conditions.headcount" :min="1" :max="100000" :precision="0"
                                     :controls="false" placeholder="不限" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="招聘截止">
                    <el-date-picker v-model="conditions.deadline" type="date" value-format="YYYY-MM-DD" placeholder="长期有效" />
                  </el-form-item>
                </el-col>
                <el-col :xs="24" :sm="12">
                  <el-form-item label="每周出勤">
                    <el-input-number v-model="conditions.daysPerWeek" :min="1" :max="7" :precision="0"
                                     :controls="false" placeholder="1～7 天" />
                  </el-form-item>
                </el-col>
                <el-col v-if="conditions.jobType === '实习'" :xs="24" :sm="12">
                  <el-form-item label="实习时长">
                    <el-input-number v-model="conditions.internMonths" :min="1" :max="36" :precision="0"
                                     :controls="false" placeholder="月数" />
                  </el-form-item>
                </el-col>
              </el-row>
              <el-form-item label="岗位福利">
                <el-input v-model="conditions.benefits" maxlength="200" placeholder="如：双休、餐补、转正机会" />
              </el-form-item>
              <p v-if="conditions.headcount" class="quota-hint">待确认的 Offer 和已录用人员占用名额，名额用完后暂停接收新投递。</p>
              <el-form-item label="职位描述" required>
                <el-input
                  v-model="form.description"
                  type="textarea"
                  :rows="8"
                  :disabled="aiRunning"
                  placeholder="岗位职责（可点右侧「生成 JD」自动撰写，再手动微调）"
                />
              </el-form-item>

              <el-form-item label="任职要求" required>
                <el-input
                  v-model="form.requirement"
                  type="textarea"
                  :rows="8"
                  :disabled="aiRunning"
                  placeholder="任职要求（可点右侧「生成 JD」自动撰写，再手动微调）"
                />
              </el-form-item>

              <el-button
                type="primary"
                size="large"
                :loading="saving"
                :disabled="!companyApproved"
                @click="save"
              >
                {{ isEdit ? '保存并重新提交审核' : '发布并提交审核' }}
              </el-button>
            </el-form>
          </el-card>
        </el-col>

        <!-- ══════ 右：AI 助手面板 ══════ -->
        <el-col :md="9" :xs="24">
          <el-card shadow="never" class="panel ai-panel">
            <template #header>
              <div class="ai-head">
                <b><el-icon><MagicStick /></el-icon>AI 生成 JD</b>
                <span v-if="aiProvider" class="ai-badge">由 {{ aiProvider }} 驱动</span>
              </div>
            </template>

            <p class="ai-tip">
              填写职位名称后点击生成，AI 会输出
              <code>【职位描述】</code> 与 <code>【任职要求】</code>
              两节内容，并**实时逐字填充到左侧表单**。
            </p>

            <el-input
              v-model="aiSkills"
              placeholder="重点技能（可选）：如 Java, Spring Boot, Redis"
              class="mt8"
              :disabled="aiRunning"
            />
            <el-input
              v-model="aiExtra"
              placeholder="补充信息（可选）：如 部门方向、团队规模"
              class="mt8"
              :disabled="aiRunning"
            />

            <div v-if="currentQuality" class="ai-tip">
              这份职位收到 {{ currentQuality.received }} 份，未查看 {{ currentQuality.notViewed }} 份，
              专业不符 {{ currentQuality.majorMismatch }} 份。可按这两个数改一版，不比较薪资。
            </div>
            <div class="ai-actions">
              <el-button
                v-if="!aiRunning"
                type="primary"
                class="ai-btn"
                :icon="MagicStick"
                @click="generateJd"
              >
                {{ form.description || form.requirement ? '重新生成' : '生成 JD' }}
              </el-button>
              <el-button v-else @click="stopAi">停止生成</el-button>
              <el-button v-if="currentQuality && !aiRunning" plain @click="reviseJd">按数据改一版</el-button>
            </div>

            <div class="ai-status" :class="{ running: aiRunning, error: !!aiError }">
              <span v-if="aiRunning" class="dot" />
              {{ aiHint }}
              <span v-if="aiRunning" class="ai-cursor">▌</span>
            </div>

            <div class="ai-marks">
              <span class="mark" :class="{ ok: form.description }">
                {{ form.description ? '✓' : '○' }} 【职位描述】{{ form.description.length }} 字
              </span>
              <span class="mark" :class="{ ok: form.requirement }">
                {{ form.requirement ? '✓' : '○' }} 【任职要求】{{ form.requirement.length }} 字
              </span>
            </div>

            <el-divider />

            <ul class="ai-tips">
              <li>生成结果仅供起点参考，保存时**以左侧表单内容为准**</li>
              <li>可随时点「停止生成」保留已生成的部分</li>
              <li>AI 服务异常时会自动降级到备用厂商，仍不可用则回退本地模拟</li>
            </ul>
          </el-card>
        </el-col>
      </el-row>
    </template>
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
}

.mb16 {
  margin-bottom: 16px;
}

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
}

/* AI 面板 */
.ai-head {
  @include flex-between;
  gap: 8px;

  b {
    display: inline-flex;
    align-items: center;
    gap: 6px;
  }
}

.ai-tip {
  font-size: 12.5px;
  line-height: 1.85;
  color: $text-secondary;

  code {
    padding: 1px 5px;
    border-radius: 4px;
    background: $bg-page;
    border: 1px solid $border;
    font-size: 11.5px;
    color: $primary;
  }
}

.mt8 {
  margin-top: 8px;
}

.ai-actions {
  margin-top: 12px;
}

.ai-status {
  margin-top: 12px;
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: $text-muted;
  min-height: 20px;

  &.running {
    color: $accent;
    font-weight: 500;
  }

  &.error {
    color: $status-red;
  }

  .dot {
    width: 6px;
    height: 6px;
    border-radius: 50%;
    background: $accent;
    animation: pulse 1.2s ease-in-out infinite;
  }
}

@keyframes pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.35;
    transform: scale(0.7);
  }
}

.ai-marks {
  margin-top: 10px;
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.mark {
  font-size: 12px;
  color: $text-muted;
  font-variant-numeric: tabular-nums;

  &.ok {
    color: $accent;
  }
}

.ai-tips {
  list-style: none;
  display: grid;
  gap: 8px;
  font-size: 12px;
  line-height: 1.75;
  color: $text-muted;

  li {
    position: relative;
    padding-left: 12px;

    &::before {
      content: '';
      position: absolute;
      left: 0;
      top: 7px;
      width: 4px;
      height: 4px;
      border-radius: 50%;
      background: $border;
    }
  }
}

.conditions-form :deep(.el-input-number), .conditions-form :deep(.el-date-editor) { width: 100%; min-width: 0; }
.quota-hint { color: $text-muted; margin: 0 0 16px 88px; font-size: 12px; line-height: 1.6; }
@media (max-width: $bp-lg) {
  .ai-panel {
    margin-top: 16px;
  }
}
</style>
