/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 第 0 步：数据可用性验证（只读，不改任何代码/数据）
 *
 * 目的：确认「投递策略教练」依赖的洞察，用**现有数据**是否真能算出来。
 * 如果算不出来，这个方向就不成立，后面全部白搭——所以先做这一步。
 *
 * 验证 5 项能力：
 *   A. 投递 → 已读 的耗时分布（依赖 application_status_log 的时间戳）
 *   B. 投递时机（距职位发布天数）与已读率的相关性
 *   C. 拒绝原因分布
 *   D. 面试轮次存活率（失败在哪一轮）
 *   E. 竞争度（同职位投递人数）
 */
import { createRequire } from 'node:module'
const require = createRequire(import.meta.url)
const mysql = require('mysql2/promise')

const DB = { host: '127.0.0.1', port: 3306, user: 'root', password: '123456', database: 'employment_platform' }

const conn = await mysql.createConnection(DB)
const q = async (sql, params = []) => {
  const [rows] = await conn.query(sql, params)
  return rows
}
const hr = (t) => console.log(`\n${'═'.repeat(78)}\n${t}\n${'═'.repeat(78)}`)

/* ───────────── A. 投递 → 已读 耗时 ───────────── */
hr('A. 投递 → 已读 的耗时分布')
const a = await q(`
  SELECT
    COUNT(*) AS pairs,
    ROUND(AVG(TIMESTAMPDIFF(HOUR, s.create_time, v.create_time)), 1) AS avg_hours,
    MIN(TIMESTAMPDIFF(HOUR, s.create_time, v.create_time)) AS min_hours,
    MAX(TIMESTAMPDIFF(HOUR, s.create_time, v.create_time)) AS max_hours
  FROM application_status_log s
  JOIN application_status_log v
    ON v.application_id = s.application_id AND v.to_status = 'VIEWED'
  WHERE s.to_status = 'SUBMITTED'
`)
console.log(JSON.stringify(a[0], null, 2))
console.log(a[0].pairs > 0 ? '→ ✅ 能算出「多久被查看」' : '→ ❌ 算不出来')

/* ───────────── B. 投递时机 vs 已读率 ───────────── */
hr('B. 投递时机（距职位发布时间）与已读率的相关性')
const b = await q(`
  SELECT
    CASE
      WHEN DATEDIFF(a.create_time, j.create_time) <= 3  THEN '1. 3天内'
      WHEN DATEDIFF(a.create_time, j.create_time) <= 7  THEN '2. 4-7天'
      WHEN DATEDIFF(a.create_time, j.create_time) <= 14 THEN '3. 8-14天'
      ELSE '4. 14天以上'
    END AS bucket,
    COUNT(*) AS applied,
    SUM(CASE WHEN EXISTS (
      SELECT 1 FROM application_status_log l
      WHERE l.application_id = a.id AND l.to_status = 'VIEWED'
    ) THEN 1 ELSE 0 END) AS viewed,
    ROUND(100.0 * SUM(CASE WHEN EXISTS (
      SELECT 1 FROM application_status_log l
      WHERE l.application_id = a.id AND l.to_status = 'VIEWED'
    ) THEN 1 ELSE 0 END) / COUNT(*), 1) AS view_rate_pct
  FROM application a
  JOIN job j ON j.id = a.job_id
  GROUP BY bucket
  ORDER BY bucket
`)
console.table(b)
const rates = b.map((r) => Number(r.view_rate_pct))
const spread = rates.length > 1 ? Math.max(...rates) - Math.min(...rates) : 0
console.log(`各桶已读率极差 = ${spread.toFixed(1)} 个百分点`)
console.log(spread > 10 ? '→ ✅ 存在明显差异，洞察有的可讲' : '→ ⚠️ 差异很小/平线，演示不出效果（需调整种子数据相关性）')

/* ───────────── C. 拒绝原因分布 ───────────── */
hr('C. 拒绝原因分布')
const c = await q(`
  SELECT COALESCE(reject_reason, '(未填写)') AS reason, COUNT(*) AS cnt
  FROM application WHERE status IN ('REJECTED')
  GROUP BY reason ORDER BY cnt DESC
`)
console.table(c)
console.log(c.length > 1 ? '→ ✅ 有区分度，可做归因' : '→ ⚠️ 原因单一，归因分析没有信息量')

/* ───────────── D. 面试轮次存活率 ───────────── */
hr('D. 面试轮次与结果（失败在哪一轮）')
/**
 * ⚠️ interview_record 的状态列名是 `status`，**不是** `result`（踩过）。
 *    合法值：PASSED / FAILED / PENDING_CONFIRM / CONFIRMED
 */
const d = await q(`
  SELECT round, status, COUNT(*) AS cnt,
         SUM(feedback_time IS NOT NULL) AS with_feedback
  FROM interview_record
  GROUP BY round, status ORDER BY round,
    FIELD(status, 'PASSED', 'FAILED', 'PENDING_CONFIRM', 'CONFIRMED')
`)
console.table(d)
/** 各轮通过率（只看已出结果的：PASSED / FAILED） */
const roundRates = {}
for (const r of d) {
  if (r.status === 'PASSED' || r.status === 'FAILED') {
    roundRates[r.round] ??= { passed: 0, failed: 0 }
    roundRates[r.round][r.status.toLowerCase()] = Number(r.cnt)
  }
}
const rateRows = Object.entries(roundRates).map(([round, v]) => ({
  round,
  passed: v.passed,
  failed: v.failed,
  passRate: ((100 * v.passed) / (v.passed + v.failed)).toFixed(1) + '%',
}))
console.table(rateRows)
const passRates = rateRows.map((r) => Number(r.passRate.replace('%', '')))
/**
 * ⚠️ 这个口径**仅供参考、不要用它下结论**（踩过）：
 *    它只统计"已出结果"的 PASSED/FAILED，把每轮尚未决出结果的
 *    PENDING_CONFIRM / CONFIRMED **排除在分母外**，
 *    导致分母偏小、抖动大，实测给出 91% → 84% → 86% 这种**非单调**结果，
 *    与下方条件通过率的结论相反。
 *    真正有意义的是**条件通过率**（见下），它用"是否进入下一轮"作判据，不含未决态。
 */
const strictlyDecreasing = passRates.every((r, i) => i === 0 || r < passRates[i - 1])
console.log(
  `   （参考口径：仅已出结果的 PASSED/FAILED → ${passRates.join('% / ')}%，` +
    `${strictlyDecreasing ? '逐轮递减' : '非单调，不作为结论'}）`,
)

/**
 * ⭐ 更有意义的口径：**条件通过率**（进了这一轮的人里，有多少进到下一轮）。
 *
 * 为什么不看 PASSED/FAILED 直接算（踩过）：
 *   每轮的记录里都混着尚未出结果的 PENDING_CONFIRM / CONFIRMED，
 *   把它们排除后分母过小、抖动大，实测会得出 91% → 84% → 86% 这种**非单调**结果，
 *   故事讲不通。而"是否进入下一轮"是**可直接观测、不含未决态**的硬事实：
 *   第 N 轮候选集 = 有 round ≥ N 记录的投递；其中进入 N+1 的 = 有 round ≥ N+1 记录的。
 */
const [maxRoundRow] = await q(`SELECT COALESCE(MAX(round), 0) AS maxRound FROM interview_record`)
const maxR = Number(maxRoundRow.maxRound)
const arrivedAt = {}
for (let n = 1; n <= maxR; n++) {
  // 注意 q() 已返回 rows（非 [rows]），不要再解构一层
  const [row] = await q(
    `SELECT COUNT(DISTINCT application_id) AS c FROM interview_record WHERE round >= ?`,
    [n],
  )
  arrivedAt[n] = Number(row.c)
}
const funnelRows = []
for (let n = 1; n < maxR; n++) {
  const here = arrivedAt[n]
  const next = arrivedAt[n + 1]
  funnelRows.push({
    轮次: n,
    到达: here,
    进入下一轮: next,
    条件通过率: here ? ((100 * next) / here).toFixed(1) + '%' : '-',
  })
}
console.table(funnelRows)
const condRates = funnelRows.map((r) => Number(String(r.条件通过率).replace('%', '')))
const condDecreasing = condRates.every((r, i) => i === 0 || r < condRates[i - 1])
console.log(
  condDecreasing
    ? '→ ✅ 条件通过率逐轮递减：能讲出"越往后越难、失败卡在哪一轮"'
    : `→ ⚠️ 条件通过率非递减（${condRates.join('% → ')}%），轮次归因说服力弱`,
)

/* ───────────── E. 竞争度 ───────────── */
hr('E. 竞争度（同职位投递人数分布）')
const e = await q(`
  SELECT
    COUNT(*) AS jobs_with_apps,
    ROUND(AVG(cnt), 1) AS avg_applicants,
    MAX(cnt) AS max_applicants
  FROM (SELECT job_id, COUNT(*) AS cnt FROM application GROUP BY job_id) t
`)
console.log(JSON.stringify(e[0], null, 2))
console.log(e[0].jobs_with_apps > 0 ? '→ ✅ 能算出每个职位的竞争度' : '→ ❌ 无数据')

/* ───────────── F. 关键：每学生的历史是否够支撑个性化 ───────────── */
hr('F. 单个学生的投递样本量（个性化建议的前提）')
const f = await q(`
  SELECT
    COUNT(*) AS students,
    SUM(CASE WHEN cnt >= 5  THEN 1 ELSE 0 END) AS ge5,
    SUM(CASE WHEN cnt >= 10 THEN 1 ELSE 0 END) AS ge10,
    SUM(CASE WHEN cnt >= 20 THEN 1 ELSE 0 END) AS ge20,
    MAX(cnt) AS max_cnt,
    ROUND(AVG(cnt), 1) AS avg_cnt
  FROM (SELECT student_id, COUNT(*) AS cnt FROM application GROUP BY student_id) t
`)
console.log(JSON.stringify(f[0], null, 2))
console.log(Number(f[0].ge5) > 0 ? '→ ✅ 有学生样本 ≥5，可演示个性化' : '→ ⚠️ 样本太少，个性化建议无从谈起')

await conn.end()
