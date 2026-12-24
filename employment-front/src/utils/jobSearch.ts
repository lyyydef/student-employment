/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
import type { LocationQuery } from 'vue-router'
import type { JobTag, JobTagType } from '@/api/job'
import type { Preference } from '@/api/career'

export const jobTagTypeLabel: Record<JobTagType, string> = {
  ROLE: '职位类别',
  SKILL: '技术栈',
  MAJOR: '专业',
}

export function jobTagQuery(tag: JobTag) {
  return tag.type === 'MAJOR' ? { major: tag.value } : { tag: tag.value, label: tag.label }
}

export function readJobFilters(query: LocationQuery) {
  const salary = Number(query.minSalary)
  return {
    keyword: typeof query.kw === 'string' ? query.kw.trim() : '',
    tag: typeof query.tag === 'string' ? query.tag : undefined,
    major: typeof query.major === 'string' ? query.major : undefined,
    city: typeof query.city === 'string' ? query.city.trim() : undefined,
    industry: typeof query.industry === 'string' ? query.industry.trim() : undefined,
    jobType: typeof query.jobType === 'string' ? query.jobType : undefined,
    minSalary: Number.isInteger(salary) && salary > 0 ? salary : undefined,
  }
}

export function preferenceQuery(value: Preference) {
  return {
    kw: value.positionName?.trim() || undefined,
    city: value.city?.trim() || undefined,
    industry: value.industry?.trim() || undefined,
    jobType: value.jobType || undefined,
    minSalary: value.minSalary || undefined,
  }
}
