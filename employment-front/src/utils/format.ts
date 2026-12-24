/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 展示格式化工具
 *
 * ⚠️ 时间字段的实测结论：后端 `spring.jackson.date-format: yyyy-MM-dd HH:mm:ss`
 *    对 `java.time.LocalDateTime` **不生效**（Spring Boot 的 JacksonAutoConfiguration
 *    把 date-format 只绑到 java.util.Date 的 SimpleDateFormat），实测返回的是
 *    ISO-8601：`2026-09-21T12:08:16`。
 *    即便如此，这里仍做一次"空格 → T"的归一化：Safari 对 `2026-09-21 12:08:16`
 *    这种非标准串会返回 Invalid Date，容错一行成本极低。
 */

/** 可被格式化的时间输入：后端字符串 / 时间戳 / Date 实例 */
export type DateInput = string | number | Date | null | undefined

/** 把后端的各种时间串归一化为 Date 可稳定解析的形式 */
function toDate(input: DateInput): Date | null {
  if (input === null || input === undefined || input === '') return null
  if (input instanceof Date) return Number.isNaN(input.getTime()) ? null : input
  if (typeof input === 'number') {
    const d = new Date(input)
    return Number.isNaN(d.getTime()) ? null : d
  }
  const normalized = input.trim().replace(' ', 'T')
  const d = new Date(normalized)
  return Number.isNaN(d.getTime()) ? null : d
}

const pad = (n: number) => String(n).padStart(2, '0')

/** 时间 → 展示文本；默认 `YYYY-MM-DD`，withTime=true 时补 ` HH:mm` */
export function formatDate(input: DateInput, withTime = false): string {
  const d = toDate(input)
  if (!d) return '-'
  const date = `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
  return withTime ? `${date} ${pad(d.getHours())}:${pad(d.getMinutes())}` : date
}

/** 精确到秒：面试时间等需要明确时刻的场景 */
export function formatDateTime(input: DateInput): string {
  const d = toDate(input)
  if (!d) return '-'
  return `${formatDate(d, true)}:${pad(d.getSeconds())}`
}

/** 相对时间（列表里的"3 天前"），超过 30 天回退为日期 */
export function formatFromNow(input: DateInput): string {
  const d = toDate(input)
  if (!d) return '-'
  const diff = Date.now() - d.getTime()
  if (diff < 0) return formatDate(d)
  const min = Math.floor(diff / 60000)
  if (min < 1) return '刚刚'
  if (min < 60) return `${min} 分钟前`
  const hour = Math.floor(min / 60)
  if (hour < 24) return `${hour} 小时前`
  const day = Math.floor(hour / 24)
  if (day < 30) return `${day} 天前`
  return formatDate(d)
}

/** 文件大小：B → KB → MB */
export function formatSize(bytes?: number | null): string {
  if (bytes === null || bytes === undefined) return '-'
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / 1024 / 1024).toFixed(2)} MB`
}

/**
 * JSON 数组字符串安全解析
 * 简历的 education / project / skill 三字段在后端都是 TEXT 存 JSON 串，
 * 任何一处脏数据都不应让页面白屏——解析失败一律返回空数组。
 */
export function parseJsonArray<T>(raw: string | null | undefined): T[] {
  if (!raw) return []
  try {
    const v = JSON.parse(raw) as unknown
    return Array.isArray(v) ? (v as T[]) : []
  } catch {
    return []
  }
}

/** 技能字段可能是 JSON 数组，也可能是逗号分隔的纯文本（容错） */
export function parseSkills(raw: string | null | undefined): string[] {
  const arr = parseJsonArray<string>(raw)
  if (arr.length) return arr.filter(Boolean).map((s) => String(s).trim())
  if (!raw) return []
  return raw
    .replace(/[[\]"]/g, '')
    .split(/[,，\n]/)
    .map((s) => s.trim())
    .filter(Boolean)
}

/** 截断长文本（列表卡片用） */
export function truncate(text?: string | null, max = 80): string {
  if (!text) return ''
  const flat = text.replace(/\s+/g, ' ').trim()
  return flat.length > max ? `${flat.slice(0, max)}…` : flat
}

/** 薪资兜底（后端 salary 可为 null） */
export function formatSalary(salary?: string | null): string {
  return salary?.trim() || '面议'
}

/**
 * 距离某个时刻还剩多久（用于"3 天内确认"这类倒计时提示）
 *
 * @returns 例如 `2 天 3 小时` / `已超时`；无有效时间返回空串
 */
export function formatCountdown(deadline?: DateInput): string {
  const d = toDate(deadline)
  if (!d) return ''
  const diff = d.getTime() - Date.now()
  if (diff <= 0) return '已超时'
  const totalMinutes = Math.floor(diff / 60000)
  const days = Math.floor(totalMinutes / (60 * 24))
  const hours = Math.floor((totalMinutes % (60 * 24)) / 60)
  const minutes = totalMinutes % 60
  if (days > 0) return `${days} 天 ${hours} 小时`
  if (hours > 0) return `${hours} 小时 ${minutes} 分钟`
  return `${minutes} 分钟`
}

/** 在某个时间点上加 N 天（用于根据邀约时间推算确认截止时间） */
export function addDays(input: DateInput, days: number): Date | null {
  const d = toDate(input)
  if (!d) return null
  const next = new Date(d.getTime())
  next.setDate(next.getDate() + days)
  return next
}

/** 是否已在某个 ISO 日期之后（企业审核等场景的时效判断） */
export function isPast(input: DateInput): boolean {
  const d = toDate(input)
  return d ? d.getTime() < Date.now() : false
}
