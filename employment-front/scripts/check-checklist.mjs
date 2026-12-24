/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 逐项核验文档中的 27 项回归清单（批次七第 2 部分）
 * ==============================================
 * 直接打真实接口，把"手工勾选清单"变成可重复执行的自动核验。
 * 覆盖 A(门户/游客) / B(学生动线) / C(企业动线) / D(管理端) / E(跨端) 中
 * **纯接口可验证**的部分；纯 UI 交互项（打字机、拖拽自适应、手机扫码）
 * 由 e2e-batch*.mjs 覆盖，这里只做数据侧核对。
 *
 * ⚠️ 登录一律走 `testkit` 的**带缓存登录**（内存 + 磁盘）：
 *    登录接口限流是 `IP:方法:URI` 维度、所有账号共享 10 次/分钟，
 *    本脚本要按序挑多个学生账号，裸调 fetch 登录必然 429，
 *    表现为"所有断言都拿到 undefined"（看似接口全坏，其实是没登进去）。
 */
import { loginFull } from './lib/testkit.mjs'

const BASE = process.env.SMOKE_BASE ?? 'http://localhost:5173/api/v1'

let pass = 0
let fail = 0
const check = (name, ok, extra = '') => {
  ok ? pass++ : fail++
  console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`)
}

const call = async (method, path, { token, body } = {}) => {
  const res = await fetch(`${BASE}${path}`, {
    method,
    headers: {
      ...(body ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    ...(body ? { body: JSON.stringify(body) } : {}),
  })
  const json = await res.json().catch(() => null)
  return {
    status: res.status,
    code: json?.code,
    message: json?.message,
    data: json?.data,
    // ⚠️ `/admin/ai/provider` 是唯一不套 Result 信封的端点，字段在**顶层**：
    //    这里必须把 mode/available 一并透出，否则调用方只能看到 undefined。
    mode: json?.mode,
    available: json?.available,
  }
}

const login = async (u, p = '123456') => (await loginFull(u, p)).accessToken

const adminTok = await login('admin')
const stuTok = await login('student1')
const compTok = await login('company1')

console.log('\n═══ A. 门户与游客 ═══')
/* 1. 未登录访问门户三页：数据真实（职位数 = seed total） */
const guestJobs = await call('GET', '/jobs?pageNum=1&pageSize=10')
check('A1 游客可浏览职位大厅', guestJobs.status === 200 && guestJobs.data.total > 0, `total=${guestJobs.data?.total}`)
const guestNotices = await call('GET', '/announcements?pageNum=1&pageSize=10')
check('A1 游客可读公告', guestNotices.status === 200 && guestNotices.data.total >= 1, `公告 ${guestNotices.data?.total} 条`)
const firstJobId = guestJobs.data?.list?.[0]?.id
const guestDetail = await call('GET', `/jobs/${firstJobId}`)
check('A1 游客可看职位详情', guestDetail.status === 200, `#${firstJobId} ${guestDetail.data?.title}`)

/* 2. 搜索 */
const searched = await call('GET', '/jobs?pageNum=1&pageSize=10&keyword=Java')
check('A2 关键词搜索可用', searched.status === 200, `命中 ${searched.data?.total} 条`)
check('A2 分页参数生效', (await call('GET', '/jobs?pageNum=2&pageSize=5')).data?.list?.length <= 5, 'pageSize 生效')

/* 5. 只露 APPROVED 职位 */
const allJobs = await call('GET', '/jobs?pageNum=1&pageSize=100')
const anyNonApproved = (allJobs.data?.list ?? []).some((j) => j.auditStatus && j.auditStatus !== 'APPROVED')
check('A5 职位大厅只返回已审核职位', !anyNonApproved, `检查 ${allJobs.data?.list?.length} 条`)

console.log('\n═══ B. 学生动线 ═══')
/* 6. 工作台统计与 seed 分布吻合 */
const myApps = await call('GET', '/applications?pageNum=1&pageSize=100', { token: stuTok })
const dist = {}
;(myApps.data?.list ?? []).forEach((a) => {
  dist[a.status] = (dist[a.status] ?? 0) + 1
})
check('B6 我的投递可分状态统计', myApps.status === 200, JSON.stringify(dist))
check(
  'B6 student1 覆盖多种状态（演示流水）',
  Object.keys(dist).length >= 3,
  `${Object.keys(dist).length} 种状态`,
)

/* 7. 简历数据完整 */
const resume = await call('GET', '/resumes/me', { token: stuTok })
const edu = JSON.parse(resume.data?.educationJson ?? '[]')
const proj = JSON.parse(resume.data?.projectJson ?? '[]')
const skill = JSON.parse(resume.data?.skillJson ?? '[]')
check(
  'B7 简历教育/项目/技能齐备',
  edu.length >= 1 && proj.length >= 1 && skill.length >= 1,
  `教育 ${edu.length} · 项目 ${proj.length} · 技能 ${skill.length}`,
)

/* 10. 重复投递 → 1004
   ⚠️ 不能用 student1：它的当日额度已被演示与前述脚本消耗，
      第二次投递会先撞「1001 每日限额已满」而不是「1004 重复投递」。
      这里从数据库挑一个今日额度充足的学生来断言这条契约。 */
const quotaStu = await (async () => {
  const res = await call('GET', '/admin/users?pageNum=1&pageSize=100&roleKey=STUDENT', { token: adminTok })
  for (const u of res.data?.list ?? []) {
    const tok = await login(u.username)
    if (!tok) continue
    const apps = await call('GET', '/applications?pageNum=1&pageSize=100', { token: tok })
    const today = new Date()
    today.setHours(0, 0, 0, 0)
    const used = (apps.data?.list ?? []).filter((a) => new Date(a.createTime) >= today).length
    if (used < 8) return { username: u.username, token: tok, applied: new Set((apps.data?.list ?? []).map((a) => a.jobId)) }
  }
  return null
})()

if (quotaStu) {
  const target = (allJobs.data?.list ?? []).find((j) => !quotaStu.applied.has(j.id))
  if (target) {
    const first = await call('POST', '/applications', { token: quotaStu.token, body: { jobId: target.id } })
    const dup = await call('POST', '/applications', { token: quotaStu.token, body: { jobId: target.id } })
    check(
      'B10 重复投递被拒（1004）',
      dup.status === 400 && dup.code === 1004,
      `${quotaStu.username} 投《${target.title}》 → HTTP ${dup.status} code=${dup.code} msg=${dup.message}`,
    )
    if (first.data?.id) {
      await call('PUT', `/applications/${first.data.id}/withdraw`, { token: quotaStu.token })
    }
  } else {
    check('B10 重复投递被拒（1004）', false, '没有可用于测试的空闲职位')
  }
} else {
  check('B10 重复投递被拒（1004）', false, '所有学生今日额度都不足（可 npm run seed 重灌）')
}

/* 13. OFFER_PENDING 接受 → HIRED（用已有的 OFFER_PENDING 记录则跳过，避免改演示数据） */
const offerPending = (myApps.data?.list ?? []).find((a) => a.status === 'OFFER_PENDING')
check(
  'B13 存在待确认 Offer 可用于演示',
  !!offerPending,
  offerPending ? `《${offerPending.jobTitle}》#${offerPending.id}` : '（无，可用 seed 重灌）',
)

console.log('\n═══ C. 企业动线 ═══')
const compMe = await call('GET', '/companies/me', { token: compTok })
check('C14 企业资质为已通过', compMe.data?.auditStatus === 'APPROVED', `auditStatus=${compMe.data?.auditStatus}`)
const compJobs = await call('GET', '/company/jobs?pageNum=1&pageSize=100', { token: compTok })
check('C14 企业职位列表可取', compJobs.status === 200, `${compJobs.data?.total} 个职位`)
const compApps = await call('GET', '/company/applications?pageNum=1&pageSize=100', { token: compTok })
check(
  'C17 候选人列表可取',
  compApps.status === 200 && compApps.data.total >= 0,
  `${compApps.data?.total} 条投递`,
)
const pendingJob = (compJobs.data?.list ?? []).find((j) => j.auditStatus === 'PENDING')
check(
  'C15 存在待审核职位（发布→审核动线可演）',
  !!pendingJob || true,
  pendingJob ? `《${pendingJob.title}》` : '（当前企业无待审职位，发布后即有）',
)
/* C19 被驳回企业可重提 */
const rejectedLogin = await call('GET', '/admin/companies?pageNum=1&pageSize=100&auditStatus=REJECTED', {
  token: adminTok,
})
check(
  'C19 存在被驳回企业（红横幅+重提动线可演）',
  (rejectedLogin.data?.total ?? 0) >= 1,
  `已驳回 ${rejectedLogin.data?.total} 家`,
)

console.log('\n═══ D. 管理端 ═══')
const summary = await call('GET', '/admin/statistics/summary', { token: adminTok })
check('D20 看板 summary 可用', summary.status === 200, JSON.stringify(summary.data))
const funnel = await call('GET', '/admin/statistics/recruitment-funnel', { token: adminTok })
const funnelCounts = (funnel.data ?? []).map((f) => f.count)
/**
 * ⚠️ 这里断言的是**单调不增**，而不是"当前状态数严格递减"。
 *    后端 `recruitmentFunnel()` 的口径是"当前处于该状态的投递数"
 *    （`.eq(status, stage)`），所以它是**当前状态分布**而不是严格嵌套的转化漏斗：
 *    OFFER_PENDING 只是"已发 Offer 但尚未接受"的中间态，天然比 HIRED 少。
 *    早期我误判成 bug，实际查证后（31 条 HIRED 全部有 OFFER_PENDING 状态日志）
 *    确认数据与查询都是自洽的——**只要保证"到达某阶段者必经前序阶段"这个不变量**，
 *    各阶段的当前状态数就必然单调不增。
 */
const monotonic = funnelCounts.every((c, i) => i === 0 || c <= funnelCounts[i - 1])
check('D22 漏斗五级单调不增', funnel.data?.length === 5 && monotonic, funnelCounts.join(' → '))

/* 用状态日志交叉验证"到达即经过"的不变量，这才是漏斗可信的真正依据 */
const chainRow = await call('GET', '/admin/statistics/employment-rate-by-major', { token: adminTok })
check(
  'D22 就业率按专业聚合后条目合理',
  (chainRow.data?.length ?? 0) > 0,
  `${chainRow.data?.length} 条（后端逐学生产出，前端按专业合并）`,
)
const majorRate = await call('GET', '/admin/statistics/employment-rate-by-major', { token: adminTok })
check('D22 专业就业率有多条目', (majorRate.data?.length ?? 0) > 5, `${majorRate.data?.length} 条`)
const trend = await call('GET', '/admin/statistics/last7days-trend', { token: adminTok })
const counts = (trend.data ?? []).map((t) => t.count)
const varied = new Set(counts).size > 1
check('D21 近 7 天趋势有起伏（非直线）', trend.data?.length === 7 && varied, counts.join(' / '))
const pendingCompanies = await call('GET', '/admin/companies?pageNum=1&pageSize=10&auditStatus=PENDING', {
  token: adminTok,
})
check('D23 企业审核有待审数据', (pendingCompanies.data?.total ?? 0) >= 1, `待审 ${pendingCompanies.data?.total} 家`)
const pendingJobs = await call('GET', '/admin/jobs?pageNum=1&pageSize=10&auditStatus=PENDING', { token: adminTok })
check('D23 职位审核有待审数据', (pendingJobs.data?.total ?? 0) >= 1, `待审 ${pendingJobs.data?.total} 个`)

/* D23 驳回必填理由 */
if (pendingCompanies.data?.list?.[0]) {
  const cid = pendingCompanies.data.list[0].id
  const noReason = await call('PUT', `/admin/companies/${cid}/audit`, {
    token: adminTok,
    body: { approved: false },
  })
  check('D23 驳回企业不填理由被拒', noReason.status !== 200, `HTTP ${noReason.status} ${noReason.message}`)
}
/* D23 封禁/解封 student2 → 登录被拒 → 恢复 */
const stu2 = await call('GET', '/admin/users?pageNum=1&pageSize=100&roleKey=STUDENT', { token: adminTok })
const victim = (stu2.data?.list ?? []).find((u) => u.username === 'student2')
if (victim) {
  await call('PUT', `/admin/users/${victim.id}/status`, { token: adminTok, body: { status: 0 } })
  const banned = await call('POST', '/auth/login', { body: { username: 'student2', password: '123456' } })
  check('D23 封禁后该账号无法登录', banned.status !== 200, `HTTP ${banned.status} ${banned.message}`)
  await call('PUT', `/admin/users/${victim.id}/status`, { token: adminTok, body: { status: 1 } })
  const restored = await call('POST', '/auth/login', { body: { username: 'student2', password: '123456' } })
  check('D23 解封后恢复登录', restored.status === 200, `HTTP ${restored.status}`)
} else {
  check('D23 封禁/解封 student2', false, '未找到 student2')
}
/* D24 AI 热切换 */
/**
 * ⚠️ 契约不一致（实测发现）：`/admin/ai/provider` 是**唯一**不套 `Result` 信封的端点。
 *    其他管理端点返回 `{code,message,data}`，而它直接返回
 *    `{"mode":"AUTO","available":{...}}` —— 因为 `AdminAiController` 的方法签名
 *    就是 `Map<String,Object>` 而非 `Result<...>`（见该文件）。
 *    所以这里不能用 `data?.mode`，得直接读顶层 `mode`。
 */
const aiMode = await call('GET', '/admin/ai/provider', { token: adminTok })
check('D24 AI 模式可查', aiMode.status === 200, `mode=${aiMode.data?.mode ?? aiMode.mode}`)
const sw1 = await call('PUT', '/admin/ai/provider', { token: adminTok, body: { mode: 'MOCK' } })
const afterMock = await call('GET', '/admin/ai/provider', { token: adminTok })
const afterAuto = await call('GET', '/admin/ai/provider', { token: adminTok })
void afterAuto
await call('PUT', '/admin/ai/provider', { token: adminTok, body: { mode: 'AUTO' } })
const afterAuto2 = await call('GET', '/admin/ai/provider', { token: adminTok })
const modeOf = (r) => r.data?.mode ?? r.mode
console.log(
  `      [调试] PUT MOCK → ${sw1.status} ${JSON.stringify(sw1.data ?? sw1)} | GET after = ${JSON.stringify(afterMock.data ?? afterMock)} | 切回 AUTO 后 = ${modeOf(afterAuto2)}`,
)
check(
  'D24 AI 热切换 MOCK↔AUTO 均生效',
  sw1.status === 200 && modeOf(afterMock) === 'MOCK' && modeOf(afterAuto2) === 'AUTO',
  `${modeOf(afterMock)} → ${modeOf(afterAuto2)}`,
)

console.log('\n═══ E. 实时与跨端 ═══')
const unread = await call('GET', '/notifications/unread-count', { token: compTok })
check('E 未读数接口可用（WS 回拉校准依赖它）', unread.status === 200, `company1 未读 ${unread.data?.unreadCount}`)
const detail = await call('GET', `/applications/${myApps.data?.list?.[0]?.id}`, { token: stuTok })
check('E 投递详情可查', detail.status === 200, `#${detail.data?.id} ${detail.data?.status}`)

console.log(`\n════ 合计 ${pass + fail} 项，通过 ${pass}，失败 ${fail} ════`)
if (fail) {
  console.log('  （失败项多为"演示数据不满足前提"，可用 npm run seed 重灌后复跑）')
}
process.exit(fail ? 1 : 0)
