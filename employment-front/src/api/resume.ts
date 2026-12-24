/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { http } from '@/utils/request'
import { parseJsonArray } from '@/utils/format'
import type { AttachmentVO } from './application'
import type { PageResult } from '@/types/api'

export type { AttachmentVO }

/**
 * 结构化简历字段
 *
 * ⚠️ 数据来源不可控——学生手填、种子脚本写入、历史数据都可能用不同键名。
 * 实测后端 data.sql 的种子数据用的是 `education` 与 `description`/`role`，
 * 而 API文档 示例用的是 `degree` 与 `desc`。因此前端统一用
 * `pickEducation()` / `pickProject()` 做兼容读取，**不要直接取 e.degree**。
 */
export interface EducationItem {
  school?: string
  major?: string
  /** 文档口径 */
  degree?: string
  /** 种子数据口径（data.sql 用的是 education） */
  education?: string
  startDate?: string
  endDate?: string
}

export interface ProjectItem {
  name?: string
  /** 文档口径 */
  desc?: string
  /** 种子数据口径（data.sql 用的是 description） */
  description?: string
  /** 种子数据里额外有 role 字段 */
  role?: string
  startDate?: string
  endDate?: string
}

export interface InternshipItem {
  company?: string
  role?: string
  desc?: string
  startDate?: string
  endDate?: string
}

/** 简历视图对象（common/vo/ResumeVO.java；一人可多份，isDefault 标记默认对外） */
export interface ResumeVO {
  id?: number
  studentId?: number
  /** 简历标题 */
  title?: string
  /** 是否默认对外使用：1是 0否 */
  isDefault?: number
  educationJson: string | null
  projectJson: string | null
  skillJson: string | null
  summary?: string | null
  intention?: string | null
  phone?: string | null
  email?: string | null
  city?: string | null
  github?: string | null
  internshipJson?: string | null
  campusJson?: string | null
  attachments: AttachmentVO[] | null
  createTime?: string
  updateTime?: string
}

export interface ResumeSavePayload {
  title?: string
  educationJson: string
  projectJson?: string
  skillJson?: string
  summary?: string
  intention?: string
  phone?: string
  email?: string
  city?: string
  github?: string
  internshipJson?: string
  campusJson?: string
}

/**
 * 简历表单挂载模型（收敛 JSON 字符串 ⇄ 数组 的双向转换）
 */
export interface ResumeFillResult {
  title: string
  intention?: string
  phone?: string
  email?: string
  city?: string
  github?: string
  summary?: string
  education: EducationItem[]
  projects: ProjectItem[]
  internships?: InternshipItem[]
  skills: string[]
  campus?: string[]
  provider: string
}

export interface ResumeForm {
  title: string
  intention: string
  phone: string
  email: string
  city: string
  github: string
  summary: string
  education: EducationItem[]
  projects: ProjectItem[]
  internships: InternshipItem[]
  skills: string[]
  campus: string[]
  attachments: AttachmentVO[]
}

export interface ResumeVersionSummary {
  resumeId: number
  versionNo: number
  reason: string
  capturedAt: string
}

export interface ResumeVersion extends ResumeVersionSummary {
  resume: ResumeVO
  attachments: AttachmentVO[]
}

export const resumesApi = {
  /**
   * 手机/其它概览页用的"我的简历"入口：返回**默认对外**那份（缺行后端自动建档）。
   */
  me: () => http.get<ResumeVO>('/resumes/me'),

  /** 保存/更新默认简历（兼容旧入口，实际由新页面走 updateById） */
  update: (data: ResumeSavePayload) => http.put<ResumeVO>('/resumes/me', data),

  /** 我的全部简历（默认排最前） */
  list: () => http.get<ResumeVO[]>('/resumes'),

  /** 新建简历（第一份自动设为默认） */
  create: (data: ResumeSavePayload) => http.post<ResumeVO>('/resumes', data),

  /** 读取某一份简历 */
  getById: (id: number) => http.get<ResumeVO>(`/resumes/${id}`),

  versions: (id: number, pageNum: number, pageSize: number) =>
    http.get<PageResult<ResumeVersionSummary>>(`/resumes/${id}/versions`, { pageNum, pageSize }),

  version: (id: number, number: number) => http.get<ResumeVersion>(`/resumes/${id}/versions/${number}`),

  /** 更新某一份简历 */
  updateById: (id: number, data: ResumeSavePayload) =>
    http.put<ResumeVO>(`/resumes/${id}`, data),

  /** 设为默认对外使用 */
  setDefault: (id: number) => http.put<ResumeVO>(`/resumes/${id}/default`),

  /** 删除简历（删除默认后后端自动把最新一份提升为默认） */
  remove: (id: number) => http.delete<void>(`/resumes/${id}`),

  /** 用已上传的 PDF 让当前模型整理可填字段 */
  fillFromPdf: (attachmentId: number) =>
    http.post<ResumeFillResult>(`/ai/resume/fill/${attachmentId}`, undefined, { timeout: 60000 }),

  removeAttachment: (attachmentId: number) => http.delete<void>(`/files/${attachmentId}`),

  createWithPdf: (data: ResumeSavePayload, file: File) => {
    const form = new FormData()
    form.append('resume', new Blob([JSON.stringify(data)], { type: 'application/json' }))
    form.append('file', file)
    return http.upload<ResumeVO>('/files/resume', form)
  },

  /**
   * 上传 PDF 附件（仅 PDF ≤5MB），绑定到指定简历；resumeId 为空时绑定默认简历。
   */
  uploadAttachment: (file: File, resumeId?: number) => {
    const form = new FormData()
    form.append('file', file)
    if (resumeId) form.append('resumeId', String(resumeId))
    return http.upload<AttachmentVO>('/files/upload', form)
  },

  /**
   * 🎤 确保至少有一份（默认）简历存在（投递前置需要简历行）
   *
   * 现后端 GET /resumes/me 缺行会自动建默认简历，因此通常直接返回即可；
   * 这里保留一次兜底 PUT，作为后端行为回退时的保险。
   */
  /**
   * 企业能看到的内容：教育、项目、技能、附件至少有一项。
   * 空数组和空白字段都不算，避免新学生用一份空白简历投出去。
   */
  isReady(resume: ResumeVO | null | undefined): boolean {
    if (!resume) return false
    const education = parseJsonArray<EducationItem>(resume.educationJson).some(
      (item) => !!(item.school || item.major || item.degree || item.education),
    )
    const projects = parseJsonArray<ProjectItem>(resume.projectJson).some(
      (item) => !!(item.name || item.desc || item.description),
    )
    const skills = parseJsonArray<string>(resume.skillJson).some((item) => item.trim())
    const internships = parseJsonArray<InternshipItem>(resume.internshipJson).some(
      (item) => !!(item.company || item.desc),
    )
    const campus = parseJsonArray<string>(resume.campusJson).some((item) => item.trim())
    return education || projects || skills || internships || campus || !!resume.summary?.trim() || (resume.attachments?.length ?? 0) > 0
  },

  async ensureExists(): Promise<ResumeVO> {
    const resume = await resumesApi.me()
    if (resume?.id) return resume
    return resumesApi.update({ title: '我的简历', educationJson: '[]', projectJson: '[]', skillJson: '[]' })
  },
}

/** 把一行 ResumeVO 反序列化为表单模型 */
export function toResumeForm(r: ResumeVO | null | undefined): ResumeForm {
  return {
    title: r?.title || '我的简历',
    intention: r?.intention || '',
    phone: r?.phone || '',
    email: r?.email || '',
    city: r?.city || '',
    github: r?.github || '',
    summary: r?.summary || '',
    education: parseJsonArr<EducationItem>(r?.educationJson),
    projects: parseJsonArr<ProjectItem>(r?.projectJson),
    internships: parseJsonArr<InternshipItem>(r?.internshipJson),
    skills: parseJsonArr<string>(r?.skillJson),
    campus: parseJsonArr<string>(r?.campusJson),
    attachments: r?.attachments ?? [],
  }
}

/** 把表单模型序列化为提交载荷 */
export function toSavePayload(form: ResumeForm): ResumeSavePayload {
  return {
    title: form.title,
    educationJson: JSON.stringify(form.education),
    projectJson: JSON.stringify(form.projects),
    skillJson: JSON.stringify(form.skills),
    summary: form.summary,
    intention: form.intention,
    phone: form.phone,
    email: form.email,
    city: form.city,
    github: form.github,
    internshipJson: JSON.stringify(form.internships),
    campusJson: JSON.stringify(form.campus),
  }
}

function parseJsonArr<T>(raw: string | null | undefined): T[] {
  try {
    const v = JSON.parse(raw || '[]')
    return Array.isArray(v) ? (v as T[]) : []
  } catch {
    return []
  }
}

/* ─────────── 结构化字段的兼容读取 ─────────── */

/** 学历：优先 degree，回退 education（种子数据口径） */
export function pickDegree(e: EducationItem | null | undefined): string {
  return e?.degree || e?.education || ''
}

/** 项目描述：优先 desc，回退 description */
export function pickProjectDesc(p: ProjectItem | null | undefined): string {
  return p?.desc || p?.description || ''
}
