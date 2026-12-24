<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  Delete,
  Download,
  EditPen,
  MagicStick,
  Plus,
  Star,
  UploadFilled,
  View,
} from '@element-plus/icons-vue'
import {
  resumesApi,
  toResumeForm,
  toSavePayload,
  type AttachmentVO,
  type EducationItem,
  type InternshipItem,
  type ProjectItem,
  type ResumeFillResult,
  type ResumeVO,
} from '@/api/resume'
import { downloadAuthed } from '@/utils/download'
import { formatDate, formatSize } from '@/utils/format'
import ResumeEffectPanel from '@/components/ResumeEffectPanel.vue'
import ResumeVersionDialog from '@/components/ResumeVersionDialog.vue'
import ResumeDiagnosisDialog from '@/components/ResumeDiagnosisDialog.vue'
import { applicationsApi, type ResumeEffect } from '@/api/application'

/**
 * 简历管理（重构）：多份简历 + 抽屉编辑
 *
 * 页面职责：
 *   · 主体展示已保存的所有简历（默认对外那份带高亮标识，可点选"切换展示"）；
 *   · "新建简历" 按钮 → 打开抽屉（结构化编辑 + PDF 上传都在抽屉里）；
 *   · 任一简历可"设为默认"（对外投递/AI 诊断/智能匹配都读取默认那份）；
 *   · 删除默认简历后，后端自动把最新一份提升为默认；
 *   · 无简历时给出创建引导空态。
 */
const loading = ref(false)
const resumes = ref<ResumeVO[]>([])
const effect = ref<ResumeEffect | null>(null)
const currentId = ref<number | null>(null)
const historyResumeId = ref<number | null>(null)

const current = computed<ResumeVO | null>(
  () => resumes.value.find((r) => r.id === currentId.value) ?? resumes.value[0] ?? null,
)
const currentForm = computed(() => (current.value ? toResumeForm(current.value) : null))

/* ── 列表加载 ── */
async function load(selectId?: number | null) {
  loading.value = true
  try {
    resumes.value = await resumesApi.list()
    // 默认优先 → 列表首位；删除默认后后端自动提升最新一份，这里跟随重新选中
    currentId.value =
      selectId != null && resumes.value.some((r) => r.id === selectId)
        ? selectId
        : (resumes.value.find((r) => r.id === resumes.value[0]?.id)?.id ?? null)
  } catch {
    /* request 层已提示 */
  } finally {
    loading.value = false
  }
}

async function setDefault(id: number) {
  try {
    await resumesApi.setDefault(id)
    ElMessage.success('已将「' + titleOf(id) + '」设为默认，投递与 AI 诊断将使用这份简历')
    await load(id)
  } catch {
    /* request 层已提示 */
  }
}

async function removeResume(id: number) {
  const t = titleOf(id)
  try {
    await ElMessageBox.confirm(
      `确定删除简历「${t}」吗？删除后无法恢复为可编辑简历，已投递的版本和附件仍会保留。若删除的是默认简历，将自动切换最新的一份为默认。`,
      '删除简历',
      {
        type: 'warning',
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        center: true,
      },
    )
  } catch {
    return
  }
  try {
    await resumesApi.remove(id)
    ElMessage.success('简历已删除')
    if (id === currentId.value) currentId.value = null
    await load()
  } catch {
    /* request 层已提示 */
  }
}

function titleOf(id: number): string {
  return resumes.value.find((r) => r.id === id)?.title || '简历'
}

/** 统计某 JSON 数组字符串里的条目数 */
function countOf(json: string | null | undefined, label: string): string {
  try {
    const arr = JSON.parse(json || '[]')
    return `${Array.isArray(arr) ? arr.length : 0} ${label}`
  } catch {
    return `0 ${label}`
  }
}

/* ── 抽屉：新建 / 编辑 ── */
const drawerVisible = ref(false)
const drawerMode = ref<'create' | 'edit'>('create')
const editingId = ref<number | null>(null)
const saving = ref(false)

const formTitle = ref('')
const intention = ref('')
const phone = ref('')
const email = ref('')
const city = ref('')
const github = ref('')
const summary = ref('')
const education = ref<EducationItem[]>([])
const projects = ref<ProjectItem[]>([])
const internships = ref<InternshipItem[]>([])
const skills = ref<string[]>([])
const campus = ref<string[]>([])
const skillInput = ref('')
const attachments = ref<AttachmentVO[]>([])
const uploading = ref(false)
const pendingPdf = ref<File | null>(null)
const fillingId = ref<number | null>(null)
const removingAttachmentId = ref<number | null>(null)

function openCreate() {
  pendingPdf.value = null
  drawerMode.value = 'create'
  editingId.value = null
  formTitle.value = ''
  intention.value = ''
  phone.value = ''
  email.value = ''
  city.value = ''
  github.value = ''
  summary.value = ''
  education.value = []
  projects.value = []
  internships.value = []
  skills.value = []
  campus.value = []
  skillInput.value = ''
  attachments.value = []
  drawerVisible.value = true
}

async function openEdit(id: number) {
  drawerMode.value = 'edit'
  editingId.value = id
  try {
    const r = await resumesApi.getById(id)
    const f = toResumeForm(r)
    formTitle.value = f.title
    intention.value = f.intention
    phone.value = f.phone
    email.value = f.email
    city.value = f.city
    github.value = f.github
    summary.value = f.summary
    education.value = f.education
    projects.value = f.projects
    internships.value = f.internships
    skills.value = f.skills
    campus.value = f.campus
    attachments.value = f.attachments
    skillInput.value = ''
  } catch {
    /* request 层已提示 */
  }
  drawerVisible.value = true
}

async function saveInDrawer() {
  if (saving.value || uploading.value || removingAttachmentId.value !== null || fillingId.value !== null) return
  const pdf = drawerMode.value === 'create' ? pendingPdf.value : null
  if (!pdf && !attachments.value.length && !education.value.length && !projects.value.length && !skills.value.length && !internships.value.length && !campus.value.length && !summary.value.trim()) {
    ElMessage.warning('请至少填写一项内容后再保存')
    return
  }
  if (!pdf && !formTitle.value.trim()) {
    ElMessage.warning('请填写简历标题')
    return
  }
  saving.value = true
  try {
    const payload = toSavePayload({
      title: formTitle.value.trim() || (pdf ? titleFromPdf(pdf) : ''),
      intention: intention.value.trim(),
      phone: phone.value.trim(),
      email: email.value.trim(),
      city: city.value.trim(),
      github: github.value.trim(),
      summary: summary.value.trim(),
      education: education.value,
      projects: projects.value,
      internships: internships.value,
      skills: skills.value,
      campus: campus.value.map((item) => item.trim()).filter(Boolean),
      attachments: attachments.value,
    })
    if (drawerMode.value === 'create') {
      const r = pdf ? await resumesApi.createWithPdf(payload, pdf) : await resumesApi.create(payload)
      ElMessage.success(pdf ? '简历已创建，PDF 已上传' : '简历已创建')
      await load(r.id)
    } else if (editingId.value != null) {
      await resumesApi.updateById(editingId.value, payload)
      ElMessage.success('简历已更新')
      await load(editingId.value)
    }
    drawerVisible.value = false
  } catch {
    /* request 层已提示 */
  } finally {
    saving.value = false
  }
}

/* ── 抽屉内结构化编辑 ── */
function addEducation() {
  education.value.push({ school: '', major: '', degree: '本科' })
}
function addProject() {
  projects.value.push({ name: '', desc: '' })
}
function addInternship() {
  internships.value.push({ company: '', role: '', desc: '' })
}
function addSkill() {
  const s = skillInput.value.trim()
  if (!s) return
  if (skills.value.includes(s)) {
    ElMessage.warning('该技能已存在')
    return
  }
  skills.value.push(s)
  skillInput.value = ''
}
function removeSkill(s: string) {
  skills.value = skills.value.filter((x) => x !== s)
}
function addCampus() {
  campus.value.push('')
}

/* ── PDF 附件上传（绑定当前抽屉编辑的简历）── */
const currentEditResumeId = computed(() => editingId.value ?? undefined)

function beforeUpload(file: File): boolean {
  const isPdf = file.type === 'application/pdf' || file.name.toLowerCase().endsWith('.pdf')
  if (!isPdf) {
    ElMessage.error('仅支持 PDF 格式')
    return false
  }
  if (file.size > 5 * 1024 * 1024) {
    ElMessage.error('文件不能超过 5MB')
    return false
  }
  return true
}

function titleFromPdf(file: File) {
  return file.name.replace(/\.pdf$/i, '').trim().slice(0, 50) || '我的简历'
}

async function selectPdf({ file }: { file: File }) {
  pendingPdf.value = file
  if (!formTitle.value.trim()) formTitle.value = titleFromPdf(file)
}

async function customUpload(options: { file: File }) {
  const resumeId = currentEditResumeId.value
  if (resumeId == null) return
  uploading.value = true
  try {
    const att = await resumesApi.uploadAttachment(options.file, resumeId)
    attachments.value = [att, ...attachments.value.filter((a) => a.id !== att.id)]
    ElMessage.success('附件上传成功')
  } catch {
    /* request 层已提示 */
  } finally {
    uploading.value = false
  }
}

async function removeAttachment(att: AttachmentVO) {
  if (removingAttachmentId.value != null) return
  removingAttachmentId.value = att.id
  try {
    await ElMessageBox.confirm(
      `删除「${att.fileName}」后会立即从当前简历移除。历史版本和已投递的简历仍可查看原附件。`,
      '删除附件',
      {
        type: 'warning',
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        center: true,
      },
    )
    await resumesApi.removeAttachment(att.id)
    if (editingId.value === att.resumeId) {
      attachments.value = attachments.value.filter((a) => a.id !== att.id)
    }
    const resume = resumes.value.find((item) => item.id === att.resumeId)
    if (resume?.attachments) resume.attachments = resume.attachments.filter((a) => a.id !== att.id)
    ElMessage.success('附件已从当前简历删除')
  } catch {
    /* 请求层已提示失败。取消确认时保留附件。 */
  } finally {
    removingAttachmentId.value = null
  }
}

function applyFill(result: ResumeFillResult) {
  if (result.title) formTitle.value = result.title
  if (result.intention) intention.value = result.intention
  if (result.phone) phone.value = result.phone
  if (result.email) email.value = result.email
  if (result.city) city.value = result.city
  if (result.github) github.value = result.github
  if (result.summary) summary.value = result.summary
  const nextEducation = (result.education || [])
    .filter((item) => item.school || item.major)
    .map((item) => ({
      school: item.school || '',
      major: item.major || '',
      degree: item.degree || '本科',
      startDate: item.startDate || '',
      endDate: item.endDate || '',
    }))
  if (nextEducation.length) education.value = nextEducation
  const nextProjects = (result.projects || [])
    .filter((item) => item.name || item.desc || item.description)
    .map((item) => ({
      name: item.name || '',
      role: item.role || '',
      desc: item.desc || item.description || '',
    }))
  if (nextProjects.length) projects.value = nextProjects
  const nextInternships = (result.internships || [])
    .filter((item) => item.company || item.desc)
    .map((item) => ({
      company: item.company || '',
      role: item.role || '',
      desc: item.desc || '',
      startDate: item.startDate || '',
      endDate: item.endDate || '',
    }))
  if (nextInternships.length) internships.value = nextInternships
  const nextSkills = (result.skills || []).flatMap((item) =>
    item.split(/[、,，;；/|]/).map((part) => part.replace(/[（(][^）)]*[）)]/g, '').trim()).filter((part) => part.length >= 2 && part.length <= 24),
  )
  if (nextSkills.length) skills.value = [...new Set(nextSkills)]
  if (result.campus?.length) campus.value = result.campus.map((item) => item.trim()).filter(Boolean)
}

async function fillFromAttachment(att: AttachmentVO) {
  fillingId.value = att.id
  try {
    const result = await resumesApi.fillFromPdf(att.id)
    applyFill(result)
    ElMessage.success(`已填入编辑框，由 ${result.provider || '当前模型'} 整理。请核对后再保存。`)
  } catch {
    /* request 层已提示 */
  } finally {
    fillingId.value = null
  }
}

async function download(att: AttachmentVO) {
  try {
    await downloadAuthed(att.downloadUrl, att.fileName)
  } catch (e) {
    ElMessage.error((e as Error).message)
  }
}

const diagnosis = ref<InstanceType<typeof ResumeDiagnosisDialog> | null>(null)
const canDiagnose = computed(
  () => !!currentForm.value && currentForm.value.education.length + currentForm.value.projects.length + currentForm.value.skills.length > 0,
)
function openAi() { diagnosis.value?.open() }

async function loadEffect() {
  effect.value = await applicationsApi.resumeEffect().catch(() => null)
}

onMounted(() => {
  load()
  loadEffect()
})
</script>

<template>
  <div v-loading="loading" class="resume-page">
    <!-- 工具条 -->
    <div class="toolbar">
      <div class="left">
        <h2>我的简历</h2>
        <span class="sub">
          {{ resumes.length }} 份简历
          <el-tag size="small" type="success" effect="plain">默认对外使用：{{ current?.title || '-' }}</el-tag>
        </span>
      </div>
      <div class="right">
        <el-button class="ai-btn" :icon="MagicStick" :disabled="!canDiagnose" @click="openAi">
          AI 简历诊断
        </el-button>
        <el-button type="primary" :icon="Plus" @click="openCreate">新建简历</el-button>
      </div>
    </div>

    <el-alert
      type="info"
      :closable="false"
      show-icon
      class="mb16"
      title="可保存多份简历；标记「默认」的那份用于投递、AI 诊断与智能匹配。删除默认简历后会自动切换最新一份为默认。"
    />

    <!-- 空态：引导创建 -->
    <el-empty v-if="!resumes.length && !loading" description="你还没有任何简历，快来创建第一份吧">
      <el-button type="primary" :icon="Plus" @click="openCreate">立即创建简历</el-button>
    </el-empty>

    <!-- 有简历：左侧列表 + 右侧详情预览（点击列表卡片切换展示） -->
    <el-row v-else :gutter="16">
      <el-col :md="9" :xs="24">
        <div class="resume-list">
          <div
            v-for="r in resumes"
            :key="r.id"
            class="resume-card"
            :class="{ active: r.id === currentId, 'is-default': r.isDefault === 1 }"
            @click="currentId = r.id!"
          >
            <div class="card-top">
              <span class="card-title" :title="r.title || '未命名简历'">
                {{ r.title || '未命名简历' }}
              </span>
              <el-tag v-if="r.isDefault === 1" size="small" type="success">默认</el-tag>
            </div>
            <div class="card-meta">
              <span>{{ countOf(r.educationJson, '教育') }}</span>
              <span>{{ countOf(r.projectJson, '项目') }}</span>
              <span>{{ countOf(r.skillJson, '技能') }}</span>
              <span>{{ r.attachments?.length || 0 }} 附件</span>
            </div>
            <div class="card-foot">
              <span class="card-time">更新于 {{ formatDate(r.updateTime, true) }}</span>
              <el-button
                v-if="r.isDefault !== 1"
                link
                type="primary"
                size="small"
                :icon="Star"
                @click.stop="setDefault(r.id!)"
              >
                设为默认
              </el-button>
            </div>
          </div>
        </div>
      </el-col>

      <el-col :md="15" :xs="24">
        <div v-if="current" :key="current.id" class="resume-detail">
          <div class="detail-head">
            <div class="detail-title">
              <b>{{ current.title || '未命名简历' }}</b>
              <el-tag v-if="current.isDefault === 1" size="small" type="success">默认（对外使用）</el-tag>
              <el-tag v-else size="small" type="info">非默认</el-tag>
            </div>
            <div class="detail-actions">
              <el-button size="small" @click="historyResumeId = current.id!">历史版本</el-button>
              <el-button size="small" :icon="EditPen" @click="openEdit(current.id!)">编辑</el-button>
              <el-button
                size="small"
                type="danger"
                plain
                :icon="Delete"
                @click="removeResume(current.id!)"
              >
                删除
              </el-button>
            </div>
          </div>

          <el-divider content-position="left">基本信息</el-divider>
          <div class="detail-line">
            <span>{{ currentForm!.intention || '求职意向未填写' }}</span>
            <span>{{ [currentForm!.phone, currentForm!.email, currentForm!.city].filter(Boolean).join(' · ') || '联系方式未填写' }}</span>
          </div>
          <p v-if="currentForm!.github" class="detail-empty">{{ currentForm!.github }}</p>
          <p v-if="currentForm!.summary">{{ currentForm!.summary }}</p>
          <div v-else class="detail-empty">个人简介未填写</div>

          <el-divider content-position="left">教育经历</el-divider>
          <template v-if="currentForm!.education.length">
            <div v-for="(e, i) in currentForm!.education" :key="i" class="detail-line">
              <b>{{ e.school }}</b>
              <span>{{ e.major }}</span>
              <span>{{ e.degree || e.education }}</span>
              <span class="muted">{{ e.startDate }}{{ e.endDate ? ' ~ ' + e.endDate : '' }}</span>
            </div>
          </template>
          <div v-else class="detail-empty">未填写</div>

          <el-divider content-position="left">项目经历</el-divider>
          <template v-if="currentForm!.projects.length">
            <div v-for="(p, i) in currentForm!.projects" :key="i" class="detail-proj">
              <b>{{ p.name }}</b>
              <span v-if="p.role" class="muted">（{{ p.role }}）</span>
              <p>{{ p.desc || p.description }}</p>
            </div>
          </template>
          <div v-else class="detail-empty">未填写</div>

          <el-divider content-position="left">实习经历</el-divider>
          <template v-if="currentForm!.internships.length">
            <div v-for="(item, i) in currentForm!.internships" :key="i" class="detail-proj">
              <b>{{ item.company }}</b>
              <span v-if="item.role" class="muted">（{{ item.role }}）</span>
              <span class="muted">{{ item.startDate }}{{ item.endDate ? ' ~ ' + item.endDate : '' }}</span>
              <p>{{ item.desc }}</p>
            </div>
          </template>
          <div v-else class="detail-empty">未填写</div>

          <el-divider content-position="left">技能</el-divider>
          <div v-if="currentForm!.skills.length" class="detail-skills">
            <el-tag v-for="s in currentForm!.skills" :key="s" effect="plain" disable-transitions>{{ s }}</el-tag>
          </div>
          <div v-else class="detail-empty">未填写</div>

          <el-divider content-position="left">校园经历与证书</el-divider>
          <div v-if="currentForm!.campus.length" class="detail-list">
            <p v-for="(item, i) in currentForm!.campus" :key="i">{{ item }}</p>
          </div>
          <div v-else class="detail-empty">未填写</div>

          <el-divider content-position="left">PDF 附件</el-divider>
          <div v-if="current.attachments?.length" class="atts">
            <div v-for="a in current.attachments" :key="a.id" class="att">
              <span class="att-name" :title="a.fileName" @click="download(a)">📄 {{ a.fileName }}</span>
              <span class="att-size">{{ formatSize(a.fileSize) }}</span>
              <el-button link type="primary" size="small" :icon="Download" @click="download(a)">
                下载
              </el-button>
            </div>
          </div>
          <div v-else class="detail-empty">未上传附件</div>
        </div>
      </el-col>
    </el-row>

    <!-- ══════ 抽屉：新建 / 编辑 简历 ══════ -->
    <el-drawer
      v-model="drawerVisible"
      :title="drawerMode === 'create' ? '新建简历' : '编辑简历'"
      size="80%"
      :close-on-click-modal="false"
      :close-on-press-escape="!saving"
      :show-close="!saving"
    >
      <div class="drawer-body">
        <section v-if="drawerMode === 'create'" class="form-card">
          <div class="sec-head">
            <b>用 PDF 创建简历</b>
            <span class="muted">可只上传 PDF，最大 5 MB</span>
          </div>
          <el-upload
            drag
            accept=".pdf,application/pdf"
            :show-file-list="false"
            :before-upload="beforeUpload"
            :http-request="selectPdf"
            :disabled="saving"
          >
            <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
            <div class="el-upload__text">拖入 PDF 或 <em>点击选择</em></div>
          </el-upload>
          <div v-if="pendingPdf" class="att">
            <span class="att-name" :title="pendingPdf.name">{{ pendingPdf.name }}</span>
            <el-button link :disabled="saving" @click="pendingPdf = null">移除待上传文件</el-button>
          </div>
        </section>
        <section class="form-card">
          <div class="sec-head">
            <b>基本信息</b>
            <span class="muted">标题用于区分多份简历，意向和联系方式会展示给企业</span>
          </div>
          <div class="field-grid two">
            <label class="field">
              <span>简历标题</span>
              <el-input v-model="formTitle" placeholder="2026秋招-Java后端" maxlength="50" />
            </label>
            <label class="field">
              <span>求职意向</span>
              <el-input v-model="intention" placeholder="Java 开发工程师 / 后端开发" maxlength="100" />
            </label>
          </div>
          <div class="field-grid four">
            <label class="field">
              <span>电话</span>
              <el-input v-model="phone" placeholder="13800000000" maxlength="20" />
            </label>
            <label class="field">
              <span>邮箱</span>
              <el-input v-model="email" placeholder="name@example.com" maxlength="100" />
            </label>
            <label class="field">
              <span>城市</span>
              <el-input v-model="city" placeholder="上海" maxlength="50" />
            </label>
            <label class="field">
              <span>GitHub / 主页</span>
              <el-input v-model="github" placeholder="github.com/name" maxlength="200" />
            </label>
          </div>
          <label class="field">
            <span>个人简介</span>
            <el-input v-model="summary" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="用 2-4 句话说明专业、方向和能做的事" />
          </label>
        </section>

        <section class="form-card">
          <div class="sec-head">
            <b>教育经历</b>
            <el-button size="small" type="primary" plain :icon="Plus" @click="addEducation">添加</el-button>
          </div>
          <div v-for="(e, i) in education" :key="i" class="entry">
            <div class="entry-head">
              <b>教育 {{ i + 1 }}</b>
              <el-button link type="danger" :icon="Delete" @click="education.splice(i, 1)">删除</el-button>
            </div>
            <div class="field-grid three">
              <label class="field">
                <span>学校</span>
                <el-input v-model="e.school" placeholder="学校名称" />
              </label>
              <label class="field">
                <span>专业</span>
                <el-input v-model="e.major" placeholder="专业名称" />
              </label>
              <label class="field">
                <span>学历</span>
                <el-select v-model="e.degree" placeholder="选择学历">
                  <el-option v-for="d in ['专科', '本科', '硕士', '博士']" :key="d" :label="d" :value="d" />
                </el-select>
              </label>
            </div>
            <div class="field-grid two">
              <label class="field">
                <span>入学时间</span>
                <el-input v-model="e.startDate" placeholder="2022-09" />
              </label>
              <label class="field">
                <span>毕业时间</span>
                <el-input v-model="e.endDate" placeholder="2026-06" />
              </label>
            </div>
          </div>
          <el-empty v-if="!education.length" description="尚未添加教育经历" :image-size="56" />
        </section>

        <section class="form-card">
          <div class="sec-head">
            <b>项目经历</b>
            <el-button size="small" type="primary" plain :icon="Plus" @click="addProject">添加</el-button>
          </div>
          <div v-for="(p, i) in projects" :key="i" class="entry">
            <div class="entry-head">
              <b>项目 {{ i + 1 }}</b>
              <el-button link type="danger" :icon="Delete" @click="projects.splice(i, 1)">删除</el-button>
            </div>
            <div class="field-grid two">
              <label class="field">
                <span>项目名称</span>
                <el-input v-model="p.name" placeholder="项目名称" />
              </label>
              <label class="field">
                <span>担任角色</span>
                <el-input v-model="p.role" placeholder="后端开发" />
              </label>
            </div>
            <div class="field-grid two">
              <label class="field">
                <span>开始时间</span>
                <el-input v-model="p.startDate" placeholder="2025-03" />
              </label>
              <label class="field">
                <span>结束时间</span>
                <el-input v-model="p.endDate" placeholder="2025-06" />
              </label>
            </div>
            <label class="field">
              <span>项目描述</span>
              <el-input v-model="p.desc" type="textarea" :rows="2" placeholder="做了什么、用了什么、结果如何" />
            </label>
          </div>
          <el-empty v-if="!projects.length" description="尚未添加项目经历" :image-size="56" />
        </section>

        <section class="form-card">
          <div class="sec-head">
            <b>实习经历</b>
            <el-button size="small" type="primary" plain :icon="Plus" @click="addInternship">添加</el-button>
          </div>
          <div v-for="(item, i) in internships" :key="i" class="entry">
            <div class="entry-head">
              <b>实习 {{ i + 1 }}</b>
              <el-button link type="danger" :icon="Delete" @click="internships.splice(i, 1)">删除</el-button>
            </div>
            <div class="field-grid two">
              <label class="field">
                <span>公司</span>
                <el-input v-model="item.company" placeholder="公司名称" />
              </label>
              <label class="field">
                <span>实习岗位</span>
                <el-input v-model="item.role" placeholder="Java 开发实习生" />
              </label>
            </div>
            <div class="field-grid two">
              <label class="field">
                <span>开始时间</span>
                <el-input v-model="item.startDate" placeholder="2025-07" />
              </label>
              <label class="field">
                <span>结束时间</span>
                <el-input v-model="item.endDate" placeholder="2025-09" />
              </label>
            </div>
            <label class="field">
              <span>工作内容</span>
              <el-input v-model="item.desc" type="textarea" :rows="2" placeholder="做了什么，结果如何" />
            </label>
          </div>
          <el-empty v-if="!internships.length" description="尚未添加实习经历" :image-size="56" />
        </section>

        <section class="form-card">
          <div class="sec-head">
            <b>专业技能</b>
            <span class="muted">命中职位要求关键词越多，匹配分越高</span>
          </div>
          <label class="field">
            <span>添加技能</span>
            <div class="skill-add">
              <el-input v-model="skillInput" placeholder="Spring Boot" @keyup.enter="addSkill" />
              <el-button type="primary" :icon="Plus" @click="addSkill">添加</el-button>
            </div>
          </label>
          <div class="skills">
            <el-tag
              v-for="s in skills"
              :key="s"
              closable
              size="large"
              effect="plain"
              disable-transitions
              @close="removeSkill(s)"
            >
              {{ s }}
            </el-tag>
            <span v-if="!skills.length" class="empty-hint">还没有技能标签</span>
          </div>
        </section>

        <section class="form-card">
          <div class="sec-head">
            <b>校园经历与证书</b>
            <el-button size="small" type="primary" plain :icon="Plus" @click="addCampus">添加</el-button>
          </div>
          <div v-for="(item, i) in campus" :key="i" class="entry">
            <label class="field">
              <span>条目 {{ i + 1 }}</span>
              <div class="skill-add">
                <el-input v-model="campus[i]" maxlength="80" placeholder="大学英语四级（CET-4）" />
                <el-button link type="danger" :icon="Delete" @click="campus.splice(i, 1)">删除</el-button>
              </div>
            </label>
          </div>
          <el-empty v-if="!campus.length" description="尚未添加校园经历或证书" :image-size="56" />
        </section>

        <section v-if="drawerMode === 'edit'" class="form-card">
          <div class="sec-head">
            <b>PDF 附件</b>
            <span class="muted">仅 PDF，不超过 5MB。文字版可让 AI 填入上方输入框</span>
          </div>
          <el-upload
            drag
            accept=".pdf,application/pdf"
            :show-file-list="false"
            :http-request="customUpload as any"
            :before-upload="beforeUpload as any"
            :disabled="uploading"
          >
            <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
            <div class="el-upload__text">
              <template v-if="uploading">上传中…</template>
              <template v-else>拖拽 PDF 到此处，或 <em>点击上传</em></template>
            </div>
          </el-upload>
          <div v-if="attachments.length" class="atts">
            <div v-for="a in attachments" :key="a.id" class="att">
              <span class="att-name" :title="a.fileName" @click="download(a)">📄 {{ a.fileName }}</span>
              <span class="att-size">{{ formatSize(a.fileSize) }}</span>
              <el-button
                link
                type="primary"
                size="small"
                :icon="MagicStick"
                :loading="fillingId === a.id"
                :disabled="removingAttachmentId === a.id"
                @click="fillFromAttachment(a)"
              >
                AI 填入
              </el-button>
              <el-button link type="primary" size="small" :icon="Download" @click="download(a)">
                下载
              </el-button>
              <el-button
                link
                type="danger"
                size="small"
                :icon="Delete"
                :aria-label="'删除附件 ' + a.fileName"
                :loading="removingAttachmentId === a.id"
                :disabled="fillingId === a.id || removingAttachmentId !== null"
                @click="removeAttachment(a)"
              />
            </div>
          </div>
          <el-empty v-else description="尚未上传附件" :image-size="56" />
        </section>
      </div>

      <template #footer>
        <div class="drawer-foot">
          <span class="muted hint">{{ drawerMode === 'create' ? '保存后立即生效' : '保存后更新此简历' }}</span>
          <span>
            <el-button :disabled="saving" @click="drawerVisible = false">取消</el-button>
            <el-button type="primary" :loading="saving" :disabled="uploading || removingAttachmentId !== null || fillingId !== null" :icon="View" @click="saveInDrawer">
              {{ drawerMode === 'edit' ? '保存' : pendingPdf ? '上传并创建' : '保存并创建' }}
            </el-button>
          </span>
        </div>
      </template>
    </el-drawer>

    <ResumeDiagnosisDialog ref="diagnosis" :resume="current" />

    <ResumeEffectPanel :effect="effect" />
    <ResumeVersionDialog v-if="historyResumeId !== null" :resume-id="historyResumeId" @close="historyResumeId = null" />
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
    display: inline-flex;
    align-items: center;
    gap: 8px;
    margin-top: 6px;
    font-size: 12px;
    color: $text-muted;
  }

  .right {
    display: flex;
    gap: 10px;
  }
}

.mb16 {
  margin-bottom: 16px;
}

.mb12 {
  margin-bottom: 12px;
}

/* ── 简历列表卡片 ── */
.resume-list {
  display: grid;
  gap: 12px;
}

.resume-card {
  @include card;
  padding: 14px 16px;
  cursor: pointer;
  transition: box-shadow 0.2s, border-color 0.2s;

  &.active {
    border-color: $primary;
    box-shadow: 0 0 0 1px $primary inset;
  }

  &.is-default {
    background: $surface;
  }

  &:hover {
    box-shadow: 0 4px 14px rgba(0, 0, 0, 0.06);
  }
}

.card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.card-title {
  font-size: 15px;
  font-weight: 600;
  color: $ink;
  @include ellipsis;
}

.card-meta {
  display: flex;
  gap: 14px;
  margin-top: 8px;
  font-size: 12.5px;
  color: $text-secondary;
}

.card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px dashed $border-light;
}

.card-time {
  font-size: 12px;
  color: $text-muted;
}

/* ── 详情预览 ── */
.resume-detail {
  @include card;
  padding: 20px 22px;
}

.detail-head {
  @include flex-between;
  gap: 12px;
  flex-wrap: wrap;
}

.detail-title {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 17px;
  color: $ink;
}

.detail-actions {
  display: flex;
  gap: 8px;
}

.detail-line {
  display: flex;
  align-items: center;
  gap: 14px;
  font-size: 14px;
  margin-top: 8px;
}

.detail-proj {
  margin-top: 10px;
  font-size: 14px;

  p {
    margin: 4px 0 0;
    color: $text-secondary;
    line-height: 1.7;
  }
}

.detail-skills,
.detail-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.detail-list {
  flex-direction: column;
  gap: 6px;

  p {
    margin: 0;
    line-height: 1.7;
  }
}

.detail-empty {
  font-size: 12.5px;
  color: $text-muted;
}

.att {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 9px 0;
  font-size: 13px;

  & + .att {
    border-top: 1px solid $border-light;
  }
}

.att-name {
  flex: 1;
  min-width: 0;
  color: $primary;
  cursor: pointer;
  @include ellipsis;

  &:hover {
    text-decoration: underline;
  }
}

.att-size {
  flex-shrink: 0;
  font-size: 12px;
  color: $text-muted;
}

/* ── 抽屉内编辑 ── */
.drawer-body {
  height: 100%;
  overflow-y: auto;
  padding: 2px 4px 12px;
}

.form-card {
  padding: 16px 18px 18px;
  border: 1px solid $border-light;
  border-radius: $radius-sm;
  background: #fff;

  & + .form-card {
    margin-top: 14px;
  }
}

.field-grid {
  display: grid;
  gap: 12px 14px;
  margin-bottom: 12px;

  &.two { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  &.three { grid-template-columns: 1.4fr 1.2fr 0.8fr; }
  &.four { grid-template-columns: repeat(4, minmax(0, 1fr)); }

  @media (max-width: 900px) {
    &.three,
    &.four { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  }
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
  margin-bottom: 12px;

  > span {
    font-size: 13px;
    font-weight: 600;
    line-height: 1;
    color: $text-secondary;
  }

  .el-select {
    width: 100%;
  }
}

.field-grid .field {
  margin-bottom: 0;
}

.entry {
  padding: 14px;
  border: 1px solid $border-light;
  border-radius: $radius-sm;
  background: $bg-page;

  & + .entry {
    margin-top: 12px;
  }
}

.entry-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;

  b {
    font-size: 13px;
    color: $ink;
  }
}

.sec-head {
  @include flex-between;
  gap: 10px;
  margin-bottom: 12px;
  font-size: 14px;
  color: $ink;
}

.row-item,
.project-item {
  padding: 12px;
  border: 1px dashed $border;
  border-radius: $radius-sm;

  & + .row-item,
  & + .project-item {
    margin-top: 10px;
  }
}

.project-item {
  border-style: solid;
  border-color: $border-light;
  background: $bg-page;
}

.row-line {
  display: flex;
  gap: 8px;
  align-items: center;

  & + .row-line {
    margin-top: 8px;
  }
}

.flex1 {
  flex: 1;
  min-width: 0;
}

.w-role {
  width: 34%;
}

.w-degree {
  width: 132px;
}

.mt8 {
  margin-top: 8px;
}

.skill-add {
  display: flex;
  gap: 8px;
  max-width: 100%;
}

.skills {
  margin-top: 14px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.empty-hint {
  font-size: 12.5px;
  color: $text-muted;
}

.muted {
  color: $text-muted;
}

.hint {
  font-size: 12px;
}

.drawer-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

</style>
