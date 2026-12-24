<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showToast } from 'vant'
import { resumesApi, pickDegree, pickProjectDesc, type EducationItem, type InternshipItem, type ProjectItem, type ResumeVO } from '@/api/resume'
import { downloadAuthed } from '@/utils/download'
import { formatDate, formatSize, parseJsonArray, parseSkills } from '@/utils/format'
import { useUserStore } from '@/stores/user'

/**
 * H5 简历预览（只读）
 *
 * 🎤 答辩可讲：移动端刻意做成**只读预览**而非编辑器——
 *   结构化简历的表单编辑（多段教育/项目、技能标签增删）在小屏上是负体验，
 *   这里只负责"随时能掏出手机给面试官看简历"，编辑引导回 PC 的简历管理页。
 *   **边界即设计**：不是没做完，是不该在手机上做。
 *
 * ⚠️ 字段兼容读取复用了 PC 端同一对函数（`pickDegree` / `pickProjectDesc`）：
 *   面试官看到的学历/项目描述不会因为键名口径不同而缺字段。
 */
const router = useRouter()
const userStore = useUserStore()

const loading = ref(true)
const resume = ref<ResumeVO | null>(null)

const education = computed(() => parseJsonArray<EducationItem>(resume.value?.educationJson))
const projects = computed(() => parseJsonArray<ProjectItem>(resume.value?.projectJson))
const skills = computed(() => parseSkills(resume.value?.skillJson))
const internships = computed(() => parseJsonArray<InternshipItem>(resume.value?.internshipJson))
const campus = computed(() => parseSkills(resume.value?.campusJson))

/** 个人信息（来自用户资料） */
const personal = computed(() => {
  const p = userStore.profile
  return {
    name: p?.realName || p?.username || '未填写',
    major: p?.major || '未填写专业',
    degree: p?.education || '未填写学历',
    graduationYear: p?.graduationYear ? `${p.graduationYear} 届` : '未填写',
  }
})

onMounted(async () => {
  try {
    resume.value = await resumesApi.me()
  } catch {
    /* request 层已提示 */
  } finally {
    loading.value = false
  }
})

async function download(fileName: string, url: string) {
  try {
    await downloadAuthed(url, fileName)
  } catch (e) {
    showToast({ message: (e as Error).message, type: 'fail' })
  }
}

const isEmpty = computed(
  () => !education.value.length && !projects.value.length && !skills.value.length,
)
</script>

<template>
  <div class="m-resume">
    <van-nav-bar title="我的简历" left-arrow fixed placeholder @click-left="router.back()" />

    <van-loading v-if="loading" class="loading">加载中…</van-loading>

    <template v-else>
      <!-- 概览 -->
      <div class="head">
        <div class="h-top">
          <b>结构化简历</b>
          <span class="muted">{{ formatDate(resume?.updateTime, true) }}</span>
        </div>
        <div class="chips">
          <van-tag :type="education.length ? 'success' : 'default'" plain size="medium">
            {{ education.length ? '✓' : '○' }} 教育 {{ education.length }}
          </van-tag>
          <van-tag :type="projects.length ? 'success' : 'default'" plain size="medium">
            {{ projects.length ? '✓' : '○' }} 项目 {{ projects.length }}
          </van-tag>
          <van-tag :type="skills.length ? 'success' : 'default'" plain size="medium">
            {{ skills.length ? '✓' : '○' }} 技能 {{ skills.length }}
          </van-tag>
        </div>
      </div>

      <van-empty v-if="isEmpty" description="简历还没有内容">
        <p class="empty-tip">手机上还不能编辑。请用电脑打开「简历管理」，至少补一项教育、项目或技能后再投递</p>
      </van-empty>

      <template v-else>
        <!-- 个人信息 -->
        <div class="block personal-block">
          <div class="p-name">{{ personal.name }}</div>
          <div class="p-meta">
            {{ personal.major }} · {{ personal.degree }} · {{ personal.graduationYear }}
          </div>
        </div>

        <!-- 教育经历 -->
        <div v-if="education.length" class="block">
          <h3>🎓 教育经历</h3>
          <div v-for="(e, i) in education" :key="i" class="line">
            <b>{{ e.school || '未填写学校' }}</b>
            <span>{{ [e.major, pickDegree(e)].filter(Boolean).join(' · ') || '—' }}</span>
            <span v-if="e.startDate || e.endDate" class="muted">
              {{ e.startDate || '?' }} — {{ e.endDate || '?' }}
            </span>
          </div>
        </div>

        <div v-if="resume?.summary || resume?.intention" class="block">
          <h3>基本信息</h3>
          <p v-if="resume?.intention">{{ resume.intention }}</p>
          <p class="muted">{{ [resume?.phone, resume?.email, resume?.city].filter(Boolean).join(' · ') }}</p>
          <p v-if="resume?.summary">{{ resume.summary }}</p>
        </div>

        <!-- 项目经历 -->
        <div v-if="projects.length" class="block">
          <h3>💻 项目经历</h3>
          <div v-for="(p, i) in projects" :key="i" class="line">
            <b>{{ p.name || '未命名项目' }}</b>
            <span v-if="p.role" class="role">{{ p.role }}</span>
            <p class="proj-desc">{{ pickProjectDesc(p) || '未填写描述' }}</p>
          </div>
        </div>

        <div v-if="internships.length" class="block">
          <h3>实习经历</h3>
          <div v-for="(item, i) in internships" :key="i" class="line">
            <b>{{ item.company || '未填写公司' }}</b>
            <span v-if="item.role" class="role">{{ item.role }}</span>
            <p class="proj-desc">{{ item.desc || '未填写描述' }}</p>
          </div>
        </div>

        <!-- 技能 -->
        <div v-if="skills.length" class="block">
          <h3>🛠 技能清单</h3>
          <div class="skills">
            <van-tag v-for="s in skills" :key="s" plain type="primary" size="medium">{{ s }}</van-tag>
          </div>
        </div>

        <div v-if="campus.length" class="block">
          <h3>校园经历与证书</h3>
          <p v-for="(item, i) in campus" :key="i">{{ item }}</p>
        </div>
      </template>

      <!-- PDF 附件 -->
      <div class="block">
        <h3>📎 PDF 附件</h3>
        <template v-if="resume?.attachments?.length">
          <van-cell
            v-for="a in resume.attachments"
            :key="a.id"
            :title="a.fileName"
            :label="formatSize(a.fileSize)"
            is-link
            @click="download(a.fileName, a.downloadUrl)"
          />
        </template>
        <p v-else class="muted empty-line">尚未上传附件</p>
      </div>

      <div class="guide">
        <p>需要修改简历？请在<b>电脑端</b>「学生端 → 简历管理」编辑结构化内容与上传 PDF。</p>
        <van-button size="small" round plain type="primary" @click="router.push('/m/jobs')">
          去看看职位
        </van-button>
      </div>
    </template>
  </div>
</template>

<style scoped lang="scss">
.m-resume {
  min-height: 100vh;
  background: $bg-page;
  padding-bottom: 24px;
}

.loading {
  padding: 40px 0;
  text-align: center;
}

.head {
  padding: 16px;
  background: #fff;
}

.h-top {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;

  b {
    font-size: 15.5px;
    color: $ink;
  }
}

.muted {
  font-size: 12px;
  color: $text-muted;
}

.chips {
  margin-top: 12px;
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.block {
  margin-top: 10px;
  padding: 14px 16px;
  background: #fff;

  h3 {
    font-size: 14.5px;
    color: $ink;
    margin-bottom: 10px;
  }

  :deep(.van-cell) {
    padding-left: 0;
    padding-right: 0;
  }
}

/* 个人信息块 */
.personal-block {
  .p-name {
    font-size: 20px;
    font-weight: 700;
    color: $ink;
    letter-spacing: 1px;
  }

  .p-meta {
    margin-top: 6px;
    font-size: 13px;
    color: $text-secondary;
  }
}

.line {
  padding: 9px 0;

  & + .line {
    border-top: 1px dashed $border-light;
  }

  b {
    display: block;
    font-size: 14px;
    color: $ink;
  }

  span {
    display: block;
    margin-top: 4px;
    font-size: 12.5px;
    color: $text-secondary;
  }

  .role {
    color: $primary;
  }
}

.proj-desc {
  margin-top: 7px;
  font-size: 13px;
  line-height: 1.85;
  color: $text-secondary;
  white-space: pre-wrap;
}

.skills {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.empty-line {
  padding: 4px 0;
}

.empty-tip {
  margin-top: 8px;
  font-size: 12px;
  color: $text-muted;
}

.guide {
  margin: 16px 16px 0;
  padding: 14px;
  border-radius: $radius;
  background: $surface;
  border: 1px solid $border;
  text-align: center;

  p {
    font-size: 12px;
    line-height: 1.8;
    color: $text-secondary;
    margin-bottom: 10px;

    b {
      color: $primary;
    }
  }
}
</style>
