<!-- Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only -->
<script setup lang="ts">
import { ElMessage } from 'element-plus'
import { downloadAuthed } from '@/utils/download'
import { parseJsonArray, parseSkills, formatDate } from '@/utils/format'
import { pickDegree, pickProjectDesc, type EducationItem, type ProjectItem, type InternshipItem, type ResumeVersion } from '@/api/resume'

defineProps<{ version: ResumeVersion }>()
async function download(url: string, name: string) {
  try { await downloadAuthed(url, name) }
  catch (error) { ElMessage.error(error instanceof Error ? error.message : '下载失败') }
}
</script>

<template>
  <article class="shared-resume">
    <h3>{{ version.resume.title || '个人简历' }}</h3>
    <small>发送时的版本 · {{ formatDate(version.capturedAt, true) }}</small>
    <p>{{ [version.resume.intention, version.resume.city, version.resume.phone, version.resume.email, version.resume.github].filter(Boolean).join(' · ') }}</p>
    <p>{{ version.resume.summary }}</p>
    <p v-for="(item, i) in parseJsonArray<EducationItem>(version.resume.educationJson)" :key="'school'+i">
      {{ [item.school, item.major, pickDegree(item), item.startDate, item.endDate].filter(Boolean).join(' · ') }}
    </p>
    <p>{{ parseSkills(version.resume.skillJson).join(' · ') }}</p>
    <section v-for="(item, i) in parseJsonArray<ProjectItem>(version.resume.projectJson)" :key="'project'+i">
      <b>{{ [item.name, item.role, item.startDate, item.endDate].filter(Boolean).join(' · ') }}</b>
      <p>{{ pickProjectDesc(item) }}</p>
    </section>
    <section v-for="(item, i) in parseJsonArray<InternshipItem>(version.resume.internshipJson)" :key="'intern'+i">
      <b>{{ [item.company, item.role, item.startDate, item.endDate].filter(Boolean).join(' · ') }}</b>
      <p>{{ item.desc }}</p>
    </section>
    <p v-for="(item, i) in parseJsonArray<string>(version.resume.campusJson)" :key="'campus'+i">{{ item }}</p>
    <el-button v-for="file in version.attachments" :key="file.id" link type="primary"
               @click="download(file.downloadUrl, file.fileName)">下载 {{ file.fileName }}</el-button>
  </article>
</template>

<style scoped>
.shared-resume { overflow-wrap: anywhere; line-height: 1.7; }
.shared-resume p { white-space: pre-wrap; margin-block: 8px; }
.shared-resume small { color: var(--text-muted); }
.shared-resume .el-button { white-space: normal; height: auto; margin: 8px 0; }
</style>
