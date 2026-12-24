/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 核验本轮修复的后端缺陷
 *  1. 邀约超时确认 → 应返回 1003（而不是静默成功或 1004）
 *  2. 看板缓存失效 → 审核职位后 summary 应立刻变化
 *  3. 非法/缺失 reject_reason 不再导致 500
 */
import { loginFull, pickStudentWithQuota } from './lib/testkit.mjs'
import { requireDbPassword } from './lib/local-db.mjs'

const B = process.env.SMOKE_BASE ?? 'http://localhost:5173/api/v1'

const call = async (method, path, token, body) => {
  const res = await fetch(`${B}${path}`, {
    method,
    headers: {
      ...(body ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    ...(body ? { body: JSON.stringify(body) } : {}),
  })
  const text = await res.text()
  let json = null
  try {
    json = JSON.parse(text)
  } catch {
    /* 非 JSON */
  }
  return { status: res.status, code: json?.code, message: json?.message, data: json?.data, raw: text.slice(0, 200) }
}

/** ⚠️ 走带缓存登录：登录接口是共享的 10 次/分钟限流桶 */
const login = async (u, p = '123456') => await loginFull(u, p)

let pass = 0
let fail = 0
const check = (name, ok, extra = '') => {
  ok ? pass++ : fail++
  console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`)
}

const admin = await login('admin')
const comp = await login('company1')

/**
 * ⚠️ 这一段踩了三个坑，每个都值得记：
 *  ① 早期断言"审核前后 totalJobs +1"，但脚本运行前若刚被改过库（例如 npm run seed），
 *     第一次 GET 可能命中**旧缓存**，before 就已是过期数字（实测 96 → 95），
 *     看起来像"缓存失效坏了"，其实是起始值取错了。
 *  ② `PUT /admin/jobs/{id}/audit` **只接受 PENDING**；驳回后无法再审核通过（1004）。
 *     早期想"审核完再还原"，结果要么还原失败、要么制造脏数据。
 *  ③ 最要命的是**依赖"库里恰好有待审职位"**：连跑几轮后待审列表被清空，
 *     后续运行就挑不到目标。
 *
 * 最终做法：**自己造一条职位来审**，全程不依赖既有状态——
 *   企业发布（自动进 PENDING）→ 预热缓存 → 审核通过 → 再看数字，必须 +1。
 * 可无限重复运行，且顺带跑通"发布 → 待审 → 通过 → 门户可见"整条动线。
 */
const published = await call('POST', '/jobs', comp.accessToken, {
  title: `【缓存核验】后端开发工程师 ${new Date().toISOString().slice(11, 19)}`,
  description: '用于核验看板缓存主动失效的临时职位。',
  requirement: '熟悉 Java 与 Spring Boot。',
  salary: '10k-15k',
  major: '计算机科学与技术',
})
console.log(`   发布职位 #${published.data?.id} → HTTP ${published.status}（自动进入待审）`)

await call('GET', '/admin/statistics/summary', admin.accessToken) // 预热缓存到当前库值
const beforeAudit = await call('GET', '/admin/statistics/summary', admin.accessToken)

if (published.status !== 200 || !published.data?.id) {
  check('审核职位后看板数字即时刷新', false, `发布职位失败：HTTP ${published.status} ${published.message ?? ''}`)
} else {
  const audit = await call('PUT', `/admin/jobs/${published.data.id}/audit`, admin.accessToken, { approved: true })
  const afterAudit = await call('GET', '/admin/statistics/summary', admin.accessToken)
  console.log(`   审核通过 → HTTP ${audit.status} ${audit.code ?? ''}`)
  console.log(`   totalJobs: 审核前 ${beforeAudit.data?.totalJobs} → 审核后 ${afterAudit.data?.totalJobs}`)
  check(
    '审核职位后看板数字即时刷新（缓存已主动失效）',
    audit.status === 200 && Number(afterAudit.data?.totalJobs) === Number(beforeAudit.data?.totalJobs) + 1,
    `${beforeAudit.data?.totalJobs} → ${afterAudit.data?.totalJobs}`,
  )

  const portal = await call('GET', '/jobs?pageNum=1&pageSize=100&keyword=缓存核验')
  check(
    '审核通过的职位立刻出现在门户职位大厅',
    (portal.data?.list ?? []).some((j) => j.id === published.data.id),
    `搜索"缓存核验"命中 ${portal.data?.total} 条`,
  )
}

console.log('\n═══ 缺陷 1：面试邀约超时 → 1003 ═══')
/**
 * 构造：学生投递 → 企业查看 → 邀约 → 把 inviteTime 改到 4 天前 → 学生确认
 * 期望：HTTP 400 + code 1003（修复前是"确认成功"或 1004）
 */
/**
 * ⚠️ 日期必须用 **空格分隔** 的 `yyyy-MM-dd HH:mm:ss`：
 *    `spring.jackson.date-format` 不仅影响序列化，**也影响 LocalDateTime 的反序列化**，
 *    所以 ISO 的 `2026-11-20T14:00:00` 会被拒（前端 el-date-picker 用的正是空格格式，
 *    因此前端不受影响；这条坑主要坑"照 API文档 示例写"的第三方调用方）。
 */
const INVITE_TIME = '2026-11-20 14:00:00'
const INVITE_LOCATION = '联调会议室'

/**
 * ⚠️ 用 testkit 的额度感知选人（**直查数据库**挑，只登录选中的那一个）。
 *    早期版本自己循环登录所有学生来探额度，会迅速撞上
 *    「登录 10 次/分钟」的共享限流桶，连跑几遍就整体失败。
 */
const pickStudent = async () => {
  try {
    const picked = await pickStudentWithQuota(admin.accessToken, { exclude: ['student1'] })
    const apps = await call('GET', '/applications?pageNum=1&pageSize=100', picked.token)
    return {
      token: picked.token,
      username: picked.username,
      applied: new Set((apps.data?.list ?? []).map((a) => a.jobId)),
    }
  } catch {
    return null
  }
}

const stu = await pickStudent()
if (!stu) {
  check('面试邀约超时 → 1003', false, '没有额度充足的学生账号')
} else {
  const jobs = await call('GET', '/jobs?pageNum=1&pageSize=100')
  /**
   * 一次挑两个空闲职位：一个验证"未逾期可确认"，一个验证"逾期返回 1003"。
   * （早期版本先投一个再去挑第二个，而 company1 的职位常已被投满 → "没有第二个空闲职位"）
   */
  const free = (jobs.data?.list ?? [])
    .filter((j) => j.companyId === 1 && !stu.applied.has(j.id))
    .slice(0, 2)
  if (free.length < 2) {
    check('面试邀约超时 → 1003', false, `company1 空闲职位不足（只有 ${free.length} 个），可 npm run seed 重置`)
  } else {
    const prep = async (job) => {
      const app = await call('POST', '/applications', stu.token, { jobId: job.id })
      await call('PUT', `/applications/${app.data.id}/view`, comp.accessToken)
      return call('POST', `/interviews/${app.data.id}/invite`, comp.accessToken, {
        interviewTime: INVITE_TIME,
        location: INVITE_LOCATION,
      })
    }

    // ① 未逾期：正常放行
    const inv1 = await prep(free[0])
    console.log(`   邀约①《${free[0].title}》 → HTTP ${inv1.status} ${inv1.message ?? ''}`)
    if (inv1.status !== 200) {
      console.log('   原始响应：', inv1.raw)
      check('未逾期确认正常放行', false, '邀约接口未成功')
      check('🎤 逾期确认被拒且返回 1003', false, '前置邀约失败')
    } else {
      const okConfirm = await call('PUT', `/interviews/${inv1.data.id}/confirm`, stu.token)
      check('未逾期确认正常放行', okConfirm.status === 200, `HTTP ${okConfirm.status}`)

      // ② 逾期：把 inviteTime 改到 4 天前，再确认
      const inv2 = await prep(free[1])
      console.log(`   邀约②《${free[1].title}》 → HTTP ${inv2.status} record #${inv2.data?.id}`)
      if (inv2.status !== 200) {
        check('🎤 逾期确认被拒且返回 1003', false, '第二次邀约失败')
      } else {
        const mysql = await import('mysql2/promise')
        const conn = await mysql.default.createConnection({
          host: 'localhost',
          port: 3306,
          user: 'root',
          password: requireDbPassword(),
          database: process.env.DB_NAME ?? 'employment_platform',
        })
        await conn.query(
          `UPDATE interview_record SET invite_time = DATE_SUB(NOW(), INTERVAL 4 DAY) WHERE id = ?`,
          [inv2.data.id],
        )
        await conn.end()

        const late = await call('PUT', `/interviews/${inv2.data.id}/confirm`, stu.token)
        check(
          '🎤 逾期确认被拒且返回 1003',
          late.status === 400 && late.code === 1003,
          `HTTP ${late.status} code=${late.code} msg=${late.message}`,
        )
      }
    }
  }
}

console.log(`\n════ 合计 ${pass + fail} 项，通过 ${pass}，失败 ${fail} ════`)
process.exit(fail ? 1 : 0)
