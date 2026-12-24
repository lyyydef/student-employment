/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import { http } from '@/utils/request'
import type { AuditStatus } from '@/types/api'

/**
 * 企业视图对象
 *
 * ⚠️ 实测差异：`GET /companies/me`（CompanyController.toVO）**不返回 username**，
 *    只有 `PUT /companies/{id}` 后的 toVO 里也没有——所以企业端品牌区应使用
 *    `userStore.profile.companyName`（登录时 UserVO 里带了公司名），
 *    不要依赖这里的 username。
 */
export interface CompanyProfile {
  id: number
  companyName: string
  industry?: string
  introduction?: string
  workplace?: string
  perks?: string
}
export interface CompanyVO extends CompanyProfile {
  licenseUrl: string | null
  auditStatus: AuditStatus
  rejectReason: string | null
  username?: string
}

export interface CompanyQuality {
  received: number
  notViewed: number
  majorMismatch: number
  dataSufficient: boolean
  hint: string | null
  jobs: {
    jobId: number
    title: string
    requiredMajor: string | null
    received: number
    notViewed: number
    majorMismatch: number
  }[]
}

export const companyApi = {
  profile: (id: number) => http.get<CompanyProfile>(`/companies/${id}/profile`),
  /** 我的企业资料（角色 COMPANY） */
  me: (signal?: AbortSignal) => http.get<CompanyVO>('/companies/me', undefined, { signal }),

  /** 本企业简历质量：只含未查看和专业不符，样本不足不给结论 */
  quality: () => http.get<CompanyQuality>('/companies/me/quality'),

  /**
   * 修改企业资料
   *
   * ⚠️ 两点契约细节（读 CompanyController 得来）：
   *  ① 路径里的 `{id}` 会与登录用户所属企业比对，不一致直接 403
   *     —— 这是"只能改本企业"的兜底，不能省；
   *  ② 已通过后修改名称或执照会回到待审核。驳回后修改资料再调用 resubmit。
   */
  update: (id: number, data: Omit<CompanyProfile, 'id'> & { licenseUrl?: string }) =>
    http.put<CompanyVO>(`/companies/${id}`, data),

  /**
   * 🎤 驳回后重提审核：REJECTED → PENDING（API文档 §9.3）
   *    完整闭环 = 先 update 改资料，再 resubmit 重提——
   *    两步都做才算走完"驳回 → 修改 → 重提"。
   */
  resubmit: (id: number) => http.put<CompanyVO>(`/companies/${id}/resubmit`),

  previewLicense: (id: number, signal?: AbortSignal) => http.get<Blob>(
    `/companies/${id}/license`,
    undefined,
    { responseType: 'blob', silent: true, signal },
  ),

  /** 上传营业执照并返回用于保存企业资料的内部引用。 */
  uploadLicense: (file: File) => {
    const form = new FormData()
    form.append('file', file)
    return http.upload<{ url: string }>('/files/upload-license', form)
  },
}
