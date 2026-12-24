/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 测试脚本共享工具
 * ================
 * 抽出来的原因（都是被反复踩出来的）：
 *
 * 1.【登录限流】`/auth/login` 有「每 IP 每分钟 10 次」限流（RateLimitInterceptor），
 *    脚本里**不要反复调 login**，集中登录一次复用 token。
 * 2.【每日投递限额】业务规则「每日最多投递 10 个」（1001）。
 *    固定用 student1 跑几轮就把额度耗光，脚本报「每日投递限额已满」而失败——
 *    这不是 bug，是测试没有自愈能力。批次七的种子数据提供了 52 个学生，
 *    这里做**额度轮转**：挑一个今日投递数 < 10 的学生用。
 * 3.【简历前置】注册接口不会创建 resume 行，没有简历直接投递会 400。
 */

import { requireDbPassword } from './local-db.mjs'

export const API_BASE = process.env.SMOKE_BASE ?? 'http://localhost:5173/api/v1'

const DAILY_APPLY_LIMIT = 10

/**
 * ⚠️ 登录限流是 `IP:方法:URI` 维度的**固定窗口 10 次/分钟**，
 *    也就是**所有脚本 + 所有账号共享同一个桶**（POST /auth/login）。
 *    一个 E2E 套件很容易一次就烧掉 5~8 次，连跑几遍必然 429。
 *
 * 三重防御（缺一不可）：
 *   ① 进程内 memo：同一账号一次运行只登一次（company1/admin 常被多处复用）；
 *   ② 429 自动退避重试：撞到限流不是失败，而是等窗口滑过再试；
 *   ③ 跨运行磁盘缓存：access token 有效期 120 分钟，缓存起来给下一次运行用，
 *      正常开发循环里几乎不再消耗登录额度。
 */
const sessionCache = new Map() // username -> { session, expireAt }
const TOKEN_TTL_MS = 110 * 60 * 1000 // 后端是 120 分钟，留 10 分钟安全边界

const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

async function readDiskCache() {
  try {
    const { readFile } = await import('node:fs/promises')
    const { fileURLToPath } = await import('node:url')
    const { dirname, join } = await import('node:path')
    const here = dirname(fileURLToPath(import.meta.url))
    const raw = await readFile(join(here, '.token-cache.json'), 'utf8')
    return JSON.parse(raw)
  } catch {
    return {}
  }
}

async function writeDiskCache(obj) {
  try {
    const { writeFile } = await import('node:fs/promises')
    const { fileURLToPath } = await import('node:url')
    const { dirname, join } = await import('node:path')
    const here = dirname(fileURLToPath(import.meta.url))
    await writeFile(join(here, '.token-cache.json'), JSON.stringify(obj, null, 2), 'utf8')
  } catch {
    /* 缓存失败不影响测试 */
  }
}

async function saveToDisk(username, session) {
  const all = await readDiskCache()
  all[username] = { session, expireAt: Date.now() + TOKEN_TTL_MS }
  await writeDiskCache(all)
}

/** 底层登录：带 429 自动退避（默认最多重试 3 次） */
export async function rawLogin(username, password, { retries = 3 } = {}) {
  for (let attempt = 0; attempt <= retries; attempt++) {
    const res = await fetch(`${API_BASE}/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password }),
    })
    if (res.status === 429 && attempt < retries) {
      // 固定窗口 1 分钟；等 22s 足以跨过窗口边界，且总分摊时间可接受
      const waitMs = 22_000
      console.log(`   ⏳ ${username} 登录被限流，等待 ${waitMs / 1000}s 后重试（第 ${attempt + 1}/${retries} 次）`)
      await sleep(waitMs)
      continue
    }
    const body = await res.json().catch(() => null)
    if (res.status !== 200 || !body?.data?.accessToken) {
      throw new Error(`登录失败 ${username}: HTTP ${res.status} ${body?.message ?? ''}`)
    }
    return body.data
  }
  throw new Error(`登录失败 ${username}: 重试 ${retries} 次后仍被限流`)
}

/**
 * 带缓存的登录（推荐所有脚本用这个）：
 * 优先内存 → 再磁盘 → 最后才真登录，并把结果写回两处缓存。
 */
export async function loginFull(username, password = '123456') {
  const memo = sessionCache.get(username)
  if (memo && memo.expireAt > Date.now()) return memo.session

  const disk = await readDiskCache()
  const cached = disk[username]
  if (cached && cached.expireAt > Date.now() && cached.session?.accessToken) {
    sessionCache.set(username, cached)
    return cached.session
  }

  const session = await rawLogin(username, password)
  const entry = { session, expireAt: Date.now() + TOKEN_TTL_MS }
  sessionCache.set(username, entry)
  await saveToDisk(username, session)
  return session
}

/** 只要 token 字符串（带缓存） */
export async function login(username, password = '123456') {
  return (await loginFull(username, password)).accessToken
}

export async function apiCall(method, path, { token, body } = {}) {
  const res = await fetch(`${API_BASE}${path}`, {
    method,
    headers: {
      ...(body ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    ...(body ? { body: JSON.stringify(body) } : {}),
  })
  const json = await res.json().catch(() => null)
  return { status: res.status, code: json?.code, message: json?.message, data: json?.data }
}

function todayStart() {
  const d = new Date()
  d.setHours(0, 0, 0, 0)
  return d
}

/** 该学生今天已投递多少（"每日限额"看的是 create_time 当天） */
async function todayApplyCount(token) {
  const res = await apiCall('GET', '/applications?pageNum=1&pageSize=100', { token })
  const list = res.data?.list ?? []
  const start = todayStart().getTime()
  return list.filter((a) => new Date(a.createTime).getTime() >= start).length
}

/**
 * 找一个"今日投递额度未满"的学生账号。
 *
 * 🎤 为什么用**直连数据库**筛人，而不是"逐个登录试"：
 *   登录接口限流键是 `IP:方法:URI`，也就是所有 `POST /auth/login` 共享
 *   **同一个每分钟 10 次**的桶。早期版本对每个候选学生都登一次，
 *   一次脚本运行就烧掉 5~10 次额度，跑两三遍立刻 429，
 *   表现为 `d` 为 null 的 `TypeError`——极难定位。
 *   改成"先查库挑人、只登录选中的那一个"后，每次运行只需 1~3 次登录，稳定可重复。
 *
 * 若数据库不可达则退化为"逐个登录试"（仍然比直接失败好）。
 */
export async function pickStudentWithQuota(adminToken, { exclude = [], verbose = true } = {}) {
  const excluded = new Set(exclude)

  /** ① 首选：直查数据库（零登录开销），再用带缓存的登录拿 token */
  const fromDb = await pickStudentFromDb(excluded)
  if (fromDb) {
    const session = await loginFull(fromDb.username, '123456')
    if (verbose) {
      console.log(
        `   选中学生 ${fromDb.username}（今日已投 ${fromDb.used}/${DAILY_APPLY_LIMIT}，剩余 ${DAILY_APPLY_LIMIT - fromDb.used}）`,
      )
    }
    return {
      username: fromDb.username,
      password: '123456',
      token: session.accessToken,
      user: session.user,
      remaining: DAILY_APPLY_LIMIT - fromDb.used,
    }
  }

  /** ② 退化路径：走接口逐个试（会消耗登录额度） */
  if (verbose) console.log('   （数据库不可达，退化为按接口逐个尝试）')
  const res = await apiCall('GET', '/admin/users?pageNum=1&pageSize=100&roleKey=STUDENT', { token: adminToken })
  const candidates = (res.data?.list ?? []).map((u) => u.username).filter((n) => n && !excluded.has(n))

  for (const username of candidates) {
    let session
    try {
      session = await loginFull(username, '123456')
    } catch {
      continue
    }
    const used = await todayApplyCount(session.accessToken)
    if (used < DAILY_APPLY_LIMIT) {
      if (verbose) {
        console.log(`   选中学生 ${username}（今日已投 ${used}/${DAILY_APPLY_LIMIT}，剩余 ${DAILY_APPLY_LIMIT - used}）`)
      }
      return { username, password: '123456', token: session.accessToken, user: session.user, remaining: DAILY_APPLY_LIMIT - used }
    }
  }
  throw new Error(
    `所有学生今日投递额度都已用尽（共试了 ${candidates.length} 个账号）。` +
      `请运行 npm run seed 重置演示数据。`,
  )
}

/** 直连数据库挑一个今日投递数 < 10 的学生（返回 null 表示不可用） */
async function pickStudentFromDb(exclude) {
  let conn
  try {
    const mysql = await import('mysql2/promise')
    conn = await mysql.default.createConnection({
      host: process.env.DB_HOST ?? 'localhost',
      port: Number(process.env.DB_PORT ?? 3306),
      user: process.env.DB_USER ?? 'root',
      password: requireDbPassword(),
      database: process.env.DB_NAME ?? 'employment_platform',
    })
    const [rows] = await conn.query(
      `SELECT u.username,
              (SELECT COUNT(*) FROM application a
                WHERE a.student_id = s.id AND a.create_time >= CURDATE()) AS used
         FROM student s
         JOIN sys_user u ON u.id = s.user_id
        WHERE u.status = 1 AND u.role_key = 'STUDENT'
        ORDER BY u.username`,
    )
    const candidate = rows.find((r) => !exclude.has(r.username) && Number(r.used) < DAILY_APPLY_LIMIT)
    if (!candidate) return null
    return { username: candidate.username, used: Number(candidate.used) }
  } catch {
    return null
  } finally {
    await conn?.end().catch(() => {})
  }
}

/** 确保简历行存在（与前端 resumesApi.ensureExists() 同一套逻辑） */
export async function ensureResume(token) {
  const me = await apiCall('GET', '/resumes/me', { token })
  if (me.data?.id) return me.data.id
  const created = await apiCall('PUT', '/resumes/me', {
    token,
    body: { educationJson: '[]', projectJson: '[]', skillJson: '[]' },
  })
  if (!created.data?.id) {
    throw new Error(`建档失败：HTTP ${created.status} ${created.message ?? ''}`)
  }
  return created.data.id
}

/** 按需注册学生（不存在则注册），返回 token */
export async function loginOrRegisterStudent(username, password = '123456') {
  const existing = await fetch(`${API_BASE}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password }),
  })
  if (existing.status === 200) {
    return (await existing.json()).data.accessToken
  }
  const reg = await fetch(`${API_BASE}/auth/register`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      username,
      password,
      roleKey: 'STUDENT',
      realName: '联调学生',
      major: '计算机科学与技术',
    }),
  })
  const body = await reg.json()
  if (reg.status !== 200 || !body?.data?.accessToken) {
    throw new Error(`注册联调学生失败：HTTP ${reg.status} ${body?.message ?? ''}`)
  }
  return body.data.accessToken
}

/* ══════════ 小断言工具（统一输出格式） ══════════ */
export function createChecker() {
  const results = []
  return {
    results,
    check(name, ok, extra = '') {
      results.push({ name, ok })
      console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`)
    },
    summary() {
      const failed = results.filter((r) => !r.ok)
      console.log(`\n════ 合计 ${results.length} 项，通过 ${results.length - failed.length}，失败 ${failed.length} ════`)
      failed.forEach((f) => console.log('  - ' + f.name))
      return failed.length
    },
  }
}
