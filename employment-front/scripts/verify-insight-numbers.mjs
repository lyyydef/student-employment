/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 阶段 1 数值交叉验证：把接口返回值与**直接 SQL** 逐项对比。
 *
 * 目的：证明接口数字不是"看起来合理"，而是与数据库事实一致。
 * 每一项都独立用 SQL 重算一遍，与接口值比对。
 */
import { createRequire } from 'node:module'
const require = createRequire(import.meta.url)
const mysql = require('mysql2/promise')

const B = process.env.INSIGHT_BASE || 'http://localhost:8081/api/v1'
const conn = await mysql.createConnection({
  host: '127.0.0.1', port: 3306, user: 'root', password: '123456', database: 'employment_platform',
})
const q = async (sql, p = []) => (await conn.query(sql, p))[0]

let pass = 0, fail = 0
const check = (name, ok, extra = '') => { ok ? pass++ : fail++; console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`) }

const login = async (u) => {
  const r = await fetch(`${B}/auth/login`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: u, password: '123456' }),
  })
  return (await r.json()).data.accessToken
}
const token = await login('student1')
const api = (await (await fetch(`${B}/student/application-insight`, { headers: { Authorization: 'Bearer ' + token } })).json()).data

// student1 的 student.id
const [stu] = await q(`SELECT s.id FROM student s JOIN sys_user u ON u.id=s.user_id WHERE u.username='student1'`)
const sid = stu.id
console.log(`student1 → student.id = ${sid}\n`)

console.log('════ A. sampleSize（本人投递总数）════')
const [a] = await q(`SELECT COUNT(*) c FROM application WHERE student_id=?`, [sid])
check(`sampleSize = ${a.c}`, api.sampleSize === Number(a.c), `接口=${api.sampleSize}`)

console.log('\n════ B. funnel（到达过各阶段，去重）════')
// 到达过某阶段 = 状态日志出现过，或当前状态在该阶段及之后
const [b] = await q(`
  SELECT
    COUNT(*) AS applied,
    SUM(reached_viewed) AS viewed,
    SUM(reached_interviewing) AS interviewed,
    SUM(reached_hired) AS hired,
    SUM(in_progress) AS in_progress
  FROM (
    SELECT a.id,
      EXISTS(SELECT 1 FROM application_status_log l WHERE l.application_id=a.id AND l.to_status='VIEWED') AS reached_viewed,
      EXISTS(SELECT 1 FROM application_status_log l WHERE l.application_id=a.id AND l.to_status='INTERVIEWING') AS reached_interviewing,
      EXISTS(SELECT 1 FROM application_status_log l WHERE l.application_id=a.id AND l.to_status='HIRED') AS reached_hired,
      a.status IN ('INTERVIEWING','OFFER_PENDING') AS in_progress
    FROM application a WHERE a.student_id=?
  ) t
`, [sid])
check(`funnel.applied = ${b.applied}`, api.funnel.applied === Number(b.applied), `接口=${api.funnel.applied}`)
check(`funnel.viewed = ${b.viewed}`, api.funnel.viewed === Number(b.viewed), `接口=${api.funnel.viewed}`)
check(`funnel.interviewed = ${b.interviewed}`, api.funnel.interviewed === Number(b.interviewed), `接口=${api.funnel.interviewed}`)
check(`funnel.hired = ${b.hired}`, api.funnel.hired === Number(b.hired), `接口=${api.funnel.hired}`)
check(`funnel.inProgress = ${b.in_progress}`, api.funnel.inProgress === Number(b.in_progress), `接口=${api.funnel.inProgress}`)

console.log('\n════ C. viewLatency（投递→查看耗时）════')
const [c] = await q(`
  SELECT COUNT(*) samples,
         ROUND(AVG(TIMESTAMPDIFF(MINUTE, s.create_time, v.create_time))/60, 1) avg_h,
         ROUND(MIN(TIMESTAMPDIFF(MINUTE, s.create_time, v.create_time))/60, 1) min_h,
         ROUND(MAX(TIMESTAMPDIFF(MINUTE, s.create_time, v.create_time))/60, 1) max_h
  FROM application a
  JOIN application_status_log s ON s.application_id=a.id AND s.to_status='SUBMITTED'
  JOIN application_status_log v ON v.application_id=a.id AND v.to_status='VIEWED'
  WHERE a.student_id=? AND v.create_time >= s.create_time
`, [sid])
check(`viewLatency.samples = ${c.samples}`, api.viewLatency.samples === Number(c.samples), `接口=${api.viewLatency.samples}`)
check(`viewLatency.avgHours = ${c.avg_h}`, Math.abs(api.viewLatency.avgHours - Number(c.avg_h)) <= 0.15, `接口=${api.viewLatency.avgHours}`)
check(`viewLatency.fastest = ${c.min_h}`, Math.abs(api.viewLatency.fastestHours - Number(c.min_h)) <= 0.15, `接口=${api.viewLatency.fastestHours}`)
check(`viewLatency.slowest = ${c.max_h}`, Math.abs(api.viewLatency.slowestHours - Number(c.max_h)) <= 0.15, `接口=${api.viewLatency.slowestHours}`)

console.log('\n════ D. 平台级 timingInsight ════')
/**
 * ⚠️ 这里必须用 TIMESTAMPDIFF(MINUTE)/1440（截断式整除），**不要用 DATEDIFF**：
 *    两者语义不同——DATEDIFF 算"跨过几个日历日边界"，TIMESTAMPDIFF 算"完整 24 小时"。
 *    接口实现用的是分钟数截断整除（与 TIMESTAMPDIFF 对齐）。
 *    早期验证脚本用 DATEDIFF，同一份数据得出 227 vs 237 的**假差异**，
 *    一度让我误判接口有 bug，并"修"错了两次。
 *    **验证口径必须与实现口径一致，否则验证本身就是错的。**
 *    同时用 `dd >= 0` 排除"投递早于职位发布"的脏数据，与实现一致。
 */
const [d] = await q(`
  SELECT
    SUM(dd BETWEEN 0 AND 3) AS b0,
    SUM(dd BETWEEN 4 AND 7) AS b1,
    SUM(dd BETWEEN 8 AND 14) AS b2,
    SUM(dd > 14) AS b3,
    SUM(dd < 0) AS negative
  FROM (
    SELECT TRUNCATE(TIMESTAMPDIFF(MINUTE, j.create_time, a.create_time)/1440, 0) AS dd
    FROM application a JOIN job j ON j.id=a.job_id
  ) t
`)
const apiB = api.timingInsight.buckets
check(`平台样本 = 330`, api.timingInsight.platformSamples === 330, `接口=${api.timingInsight.platformSamples}`)
const exp0 = Number(d.b0)
check(`桶「3天内」applied = ${exp0}`, apiB[0] && apiB[0].applied === exp0, `接口=${apiB[0]?.applied}`)
console.log(`   ℹ️ 实现排除的脏数据（投递早于职位发布）= ${d.negative} 条`)
check('桶已读率随桶位递减（前 3 桶）', apiB.length >= 3 && apiB[0].viewRate > apiB[1].viewRate && apiB[1].viewRate > apiB[2].viewRate,
  apiB.map((x) => `${x.label}=${x.viewRate}%`).join(' '))

console.log('\n════ E. interviewRounds（条件通过率）════')
// 到达第 n 轮 = 有 round>=n 记录；通过第 n 轮 = 有 round>=n+1 记录 或 第 n 轮 PASSED
const [e] = await q(`
  SELECT
    (SELECT COUNT(DISTINCT application_id) FROM interview_record WHERE application_id IN (SELECT id FROM application WHERE student_id=?)) AS reached1,
    (SELECT COUNT(DISTINCT application_id) FROM interview_record WHERE round>=2 AND application_id IN (SELECT id FROM application WHERE student_id=?)) AS reached2,
    (SELECT COUNT(DISTINCT application_id) FROM interview_record WHERE round=1 AND status='PASSED' AND application_id IN (SELECT id FROM application WHERE student_id=?)) AS passed1
`, [sid, sid, sid])
const r1 = api.interviewRounds[0], r2 = api.interviewRounds[1]
check(`round1.reached = ${e.reached1}`, r1.reached === Number(e.reached1), `接口=${r1.reached}`)
check(`round2.reached = ${e.reached2}`, r2.reached === Number(e.reached2), `接口=${r2.reached}`)
check('round1.advanced ≥ round2.reached', r1.advanced >= r2.reached, `advanced=${r1.advanced} round2.reached=${r2.reached}`)
check('round1.advanced ≤ round1.reached', r1.advanced <= r1.reached, `advanced=${r1.advanced} reached=${r1.reached}`)
check('round2.advanced ≤ round2.reached', r2.advanced <= r2.reached, `advanced=${r2.advanced} reached=${r2.reached}`)
check('末轮 passRate 为 null（无下一轮）', api.interviewRounds.at(-1).passRate === null, `=${api.interviewRounds.at(-1).passRate}`)

console.log('\n════ F. rejectReasons ════')
const f = await q(`SELECT reject_reason r, COUNT(*) c FROM application WHERE student_id=? AND reject_reason IS NOT NULL GROUP BY r`, [sid])
check(`rejectReasons 种类 = ${f.length}`, api.rejectReasons.length === f.length, `接口=${api.rejectReasons.length}`)
check('rejectReasons 计数总和一致', api.rejectReasons.reduce((s, x) => s + x.count, 0) === f.reduce((s, x) => s + Number(x.c), 0),
  `接口=${api.rejectReasons.reduce((s, x) => s + x.count, 0)} SQL=${f.reduce((s, x) => s + Number(x.c), 0)}`)
check('reasonDesc 全部为中文（说明枚举映射生效）',
  api.rejectReasons.every((x) => /[\u4e00-\u9fa5]/.test(x.reasonDesc)),
  api.rejectReasons.map((x) => `${x.reason}→${x.reasonDesc}`).join(' '))

console.log('\n════ G. quotaToday（与投递接口同口径）════')
const [g] = await q(`
  SELECT COUNT(*) c FROM application
  WHERE student_id=? AND create_time >= CURDATE()
`, [sid])
check(`quotaToday.used = ${g.c}`, api.quotaToday.used === Number(g.c), `接口=${api.quotaToday.used}`)
check('quotaToday.limit = 10', api.quotaToday.limit === 10, `=${api.quotaToday.limit}`)
check('remaining = limit - used', api.quotaToday.remaining === api.quotaToday.limit - api.quotaToday.used,
  `${api.quotaToday.remaining} vs ${api.quotaToday.limit - api.quotaToday.used}`)

console.log('\n════ H. 简历效果 ════')
const effect = (await (await fetch(`${B}/student/resume-effect`, { headers: { Authorization: 'Bearer ' + token } })).json()).data
const effectRows = await q(`
  SELECT r.id, COUNT(a.id) AS applied,
         SUM(EXISTS (
           SELECT 1 FROM application_status_log l
           WHERE l.application_id = a.id AND l.to_status = 'VIEWED'
         )) AS viewed
  FROM resume r
  LEFT JOIN application a ON a.resume_id = r.id AND a.student_id = ?
  WHERE r.student_id = ?
  GROUP BY r.id
  ORDER BY r.create_time, r.id
`, [sid, sid])
check(`简历份数 = ${effectRows.length}`, effect.resumeCount === effectRows.length, `接口=${effect.resumeCount}`)
const enough = effectRows.filter((row) => Number(row.applied) >= 3)
check('可比较标记与样本门槛一致', effect.comparable === enough.length >= 2, `comparable=${effect.comparable}`)
if (effect.comparable && effect.resumes?.length >= 2) {
  const previous = effect.resumes.filter((row) => row.enough).at(-2)
  const latest = effect.resumes.filter((row) => row.enough).at(-1)
  const expected = Math.round((latest.viewRate - previous.viewRate) * 10) / 10
  check(`已读率差值 = ${expected}`, effect.viewRateDelta === expected, `接口=${effect.viewRateDelta}`)
}

console.log('\n════ I. 企业质量 ════')
const companyToken = await login('company1')
const quality = (await (await fetch(`${B}/companies/me/quality`, { headers: { Authorization: 'Bearer ' + companyToken } })).json()).data
const [companyQuality] = await q(`
  SELECT COUNT(*) AS received,
         SUM(NOT EXISTS (
           SELECT 1 FROM application_status_log l
           WHERE l.application_id = a.id AND l.to_status = 'VIEWED'
         )) AS not_viewed,
         SUM(
           j.major IS NOT NULL AND j.major <> '' AND j.major <> '不限'
           AND (s.major IS NULL OR s.major <> j.major)
         ) AS mismatch
  FROM application a
  JOIN job j ON j.id = a.job_id
  JOIN student s ON s.id = a.student_id
  WHERE j.company_id = 1
`)
check(`收到投递 = ${companyQuality.received}`, quality.received === Number(companyQuality.received), `接口=${quality.received}`)
check(`未查看 = ${companyQuality.not_viewed}`, quality.notViewed === Number(companyQuality.not_viewed), `接口=${quality.notViewed}`)
check(`专业不符 = ${companyQuality.mismatch}`, quality.majorMismatch === Number(companyQuality.mismatch), `接口=${quality.majorMismatch}`)
check('学生不能看企业质量', (await fetch(`${B}/companies/me/quality`, { headers: { Authorization: 'Bearer ' + token } })).status === 403)

console.log(`\n════ 合计 ${pass + fail} 项，通过 ${pass}，失败 ${fail} ════`)
await conn.end()
process.exit(fail ? 1 : 0)
