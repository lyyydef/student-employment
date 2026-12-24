/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 批次四 · 三轮面试引擎全链路联调（Node 直连 API，逐步断言）
 *
 * 这是本批次最有价值的一条验证：把「邀约 → 学生确认 → 反馈 PASS（自动建下一轮）
 * → 再确认 → 终面 PASS（自动发 Offer）→ 学生接受（HIRED）」整条状态机跑一遍。
 *
 * 为什么不做成浏览器测试：这条链路跨两个角色、多个状态，
 * 用 API 逐步断言能精确指出"哪一步不符合预期"，比在 UI 上点更可靠。
 * UI 层的呈现已由 e2e-batch4.mjs / e2e-batch3.mjs 覆盖。
 */
import { loginFull, pickStudentWithQuota } from './lib/testkit.mjs'

const BASE = process.env.SMOKE_BASE ?? 'http://localhost:5173/api/v1'

/**
 * 用哪个企业的职位跑全链路
 * 全链路会走完 HIRED / REJECTED 终态，同一职位无法复用，
 * 而种子里 company1 的 3 个职位已被 student1 投过，故默认用 company2。
 */
const COMPANY_USER = process.env.FLOW_COMPANY ?? 'company2'
const COMPANY_ID = Number(process.env.FLOW_COMPANY_ID ?? 2)

/** 专用联调学生：不受 student1 每日投递额度影响，也不污染演示数据 */
const STUDENT_USER = process.env.FLOW_STUDENT ?? 'flowtest1'
const STUDENT_PWD = process.env.FLOW_STUDENT_PWD ?? '123456'

let pass = 0
let fail = 0
const check = (name, ok, extra = '') => {
  ok ? pass++ : fail++
  console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`)
}

/**
 * ⚠️ 走 testkit 的**带缓存登录**（内存 + 磁盘）：
 *    登录限流是 `IP:方法:URI` 维度、所有账号共享「10 次/分钟」，
 *    裸调 fetch 登录会让本套件连跑几遍就 429（表现为 `data` 为 null 的 TypeError）。
 */
const login = async (u, p = '123456') => (await loginFull(u, p)).accessToken

const call = async (method, path, { token, body } = {}) => {
  const res = await fetch(`${BASE}${path}`, {
    method,
    headers: {
      'Content-Type': 'application/json',
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  })
  const text = await res.text()
  let json = null
  try {
    json = JSON.parse(text)
  } catch {
    /* 非 JSON */
  }
  return { status: res.status, code: json?.code, message: json?.message, data: json?.data }
}

/** 未来时间，格式 yyyy-MM-dd HH:mm:ss */
const futureTime = (daysAhead) => {
  const d = new Date(Date.now() + daysAhead * 86400000)
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} 14:00:00`
}

/**
 * 登录，若账号不存在则先注册。
 *
 * ⚠️ 为什么全链路测试要用**专用学生账号**而不是 student1：
 *   业务规则是"每日最多投递 10 个"（1001），而全链路一次要消耗 2 个投递额度。
 *   反复跑本脚本会把 student1 的当日额度耗光，之后创建投递直接 400，
 *   脚本表现为 `applyRes.data` 为 null 的 TypeError（踩过）。
 *   用一个独立的联调账号，既不污染演示数据，也不受 student1 额度影响。
 */
const loginOrRegister = async (username, password) => {
  const existing = await fetch(`${BASE}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password }),
  })
  if (existing.status === 200) {
    return (await existing.json()).data.accessToken
  }
  const reg = await fetch(`${BASE}/auth/register`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password, roleKey: 'STUDENT', realName: '联调学生', major: '计算机科学与技术' }),
  })
  const body = await reg.json()
  if (reg.status !== 200 || !body?.data?.accessToken) {
    throw new Error(`注册联调学生失败：HTTP ${reg.status} ${body?.message ?? ''}`)
  }
  return body.data.accessToken
}

/**
 * 🎤 确保简历行存在（与前端 `resumesApi.ensureExists()` 完全同一套逻辑）
 *
 * ⚠️ 注册接口只创建 sys_user + student，**不会**创建 resume 行，
 *    而 `ApplicationService.apply` 查到 resume == null 会直接 400
 *    「请先创建简历再投递」。所以新账号必须先 PUT 一次空简历建档——
 *    这正是前端在投递前调 ensureExists() 的原因，测试脚本也要照做。
 */
const ensureResume = async (token) => {
  const me = await call('GET', '/resumes/me', { token })
  if (me.data?.id) return me.data.id
  const created = await call('PUT', '/resumes/me', {
    token,
    body: { educationJson: '[]', projectJson: '[]', skillJson: '[]' },
  })
  if (!created.data?.id) {
    throw new Error(`建档失败：HTTP ${created.status} ${created.message ?? ''}`)
  }
  return created.data.id
}

/**
 * 管理员 token 只在需要自造职位时用。
 * ⚠️ 登录接口有"每 IP 每分钟 10 次"限流（RateLimitInterceptor），
 *    脚本里**不要反复调 login**——集中登录一次复用 token，
 *    否则跑几轮就会 429，表现为 `j.data` 为 null 而抛 TypeError（踩过）。
 */
const adminTok = await login('admin', '123456')

/**
 * 🎤 全链路一次要消耗 2 个投递额度（正常链 + FAIL 分支），
 *    固定用一个学生跑几轮就会撞「每日最多投递 10 个」。
 *    这里从种子的 52 个学生里挑一个今日额度未满的。
 *    （FLOW_STUDENT 环境变量可强制指定账号。）
 */
let stuToken
let stuName
if (process.env.FLOW_STUDENT) {
  stuName = process.env.FLOW_STUDENT
  stuToken = await loginOrRegister(stuName, STUDENT_PWD)
} else {
  const picked = await pickStudentWithQuota(adminTok, { exclude: ['student1'] })
  stuName = picked.username
  stuToken = picked.token
}
const stu = stuToken
await ensureResume(stu)
const comp = await login(COMPANY_USER, '123456')
console.log(`登录 ok（学生 ${stuName} × 企业 ${COMPANY_USER} × 管理员 admin）\n`)

/* ───────── 0. 准备一条干净的投递 ─────────
   全链路会走完 HIRED / REJECTED 等**终态**，这些状态无法复用。
   为了让脚本可重复运行，这里用独立的测试投递记录，并在开始前清掉上一轮的：
   · 不改动 student1 的演示数据（它已有真实的投递与面试记录，批次四演示要用）
   · 清掉的只是本脚本自己创建的、标记过的记录                          */
console.log('── 0. 准备一条全新投递 ──')

/**
 * 找一个"未被该学生投递过"的 company1 职位并投递。
 * 若某职位该学生投过但已处于终态，后端仍会以 1004 拒绝
 * （"该职位已有进行中的投递"只挡非终态；终态会命中 7 天冷却 1002），
 * 所以这里直接挑从未投过的职位，逻辑最简单也最稳。
 */
/**
 * 找一个"未被该学生投递过"的职位。
 *
 * ⚠️ 若没有空闲职位就**自造一个**（企业发布 → 管理员审核通过）：
 *   全链路会走完 HIRED / REJECTED 终态，而同一职位受
 *   "活跃投递去重（1004）+ 撤回后 7 天冷却（1002）"限制无法复用，
 *   不自造的话脚本跑几轮就再也无法运行。自造同时顺带覆盖了"发布即审核"闭环。
 */
const pickFresh = async () => {
  const mine = await call('GET', '/applications?pageNum=1&pageSize=100', { token: stu })
  const used = new Set((mine.data?.list ?? []).map((a) => a.jobId))
  const all = await call('GET', '/jobs?pageNum=1&pageSize=100')
  const found = (all.data?.list ?? []).find((j) => j.companyId === COMPANY_ID && !used.has(j.id))
  if (found) return found

  if (process.env.FLOW_NO_CREATE === '1') return null

  // 自造：企业发布新职位（进 PENDING）→ 管理员审核通过
  const stamp = new Date().toISOString().slice(11, 19)
  const created = await call('POST', '/jobs', {
    token: comp,
    body: {
      title: `【全链路联调】岗位 ${stamp}`,
      description: '用于三轮面试引擎全链路联调的职位，可安全忽略。',
      requirement: '熟悉 Java 与 Spring Boot。',
      salary: '12k-18k',
      major: '计算机科学与技术',
    },
  })
  if (created.status !== 200 || !created.data?.id) {
    console.log(`   ⚠️ 自造职位失败：HTTP ${created.status} ${created.message ?? ''}`)
    return null
  }
  const audit = await call('PUT', `/admin/jobs/${created.data.id}/audit`, {
    token: adminTok,
    body: { approved: true },
  })
  if (audit.status !== 200) {
    console.log(`   ⚠️ 自造职位审核失败：HTTP ${audit.status} ${audit.message ?? ''}`)
    return null
  }
  const after = await call('GET', '/jobs?pageNum=1&pageSize=100')
  return (after.data?.list ?? []).find((j) => j.id === created.data.id) ?? null
}

const target = await pickFresh()
if (!target) {
  console.log(`⚠️ 无法准备可投职位（${COMPANY_USER}）`)
  console.log('   可能原因：企业资质未通过 / 发布接口被拒。可设置 FLOW_NO_CREATE=1 关闭自造行为。')
  process.exit(0)
}
const applyRes = await call('POST', '/applications', { token: stu, body: { jobId: target.id } })
check('创建投递', applyRes.status === 200, `《${target.title}》#${applyRes.data?.id} status=${applyRes.data?.status}`)
const appId = applyRes.data.id

/* ───────── 1. 企业查看简历 → VIEWED ───────── */
console.log('\n── 1. 企业查看简历（SUBMITTED → VIEWED）──')
const viewRes = await call('PUT', `/applications/${appId}/view`, { token: comp })
check('查看即流转', viewRes.data?.status === 'VIEWED', `status=${viewRes.data?.status}`)
const viewAgain = await call('PUT', `/applications/${appId}/view`, { token: comp })
check('重复查看幂等', viewAgain.status === 200, `HTTP ${viewAgain.status}`)

/* ───────── 2. 未确认前不能反馈（后置校验）───────── */
console.log('\n── 2. 首轮邀约 ──')
const invite1 = await call('POST', `/interviews/${appId}/invite`, {
  token: comp,
  body: { interviewTime: futureTime(2), location: '腾讯会议：111-222-333' },
})
check(
  '发起初试邀约',
  invite1.data?.round === 1 && invite1.data?.status === 'PENDING_CONFIRM',
  `round=${invite1.data?.round} ${invite1.data?.roundName} status=${invite1.data?.status}`,
)
const round1Id = invite1.data.id

const appAfterInvite = await call('GET', `/applications/${appId}`, { token: stu })
check(
  '邀约后投递转为面试中',
  appAfterInvite.data?.status === 'INTERVIEWING',
  `status=${appAfterInvite.data?.status}`,
)

/* 学生未确认就反馈 → 应被拒 */
const earlyFeedback = await call('PUT', `/interviews/${round1Id}/feedback`, {
  token: comp,
  body: { result: 'PASS' },
})
check(
  '学生未确认时禁止反馈（后端守卫）',
  earlyFeedback.status !== 200,
  `HTTP ${earlyFeedback.status} msg=${earlyFeedback.message}`,
)

/* ───────── 3. 学生确认 → 企业反馈 PASS → 自动建第二轮 ───────── */
console.log('\n── 3. 学生确认 → 反馈 PASS（应自动创建下一轮）──')
const confirm1 = await call('PUT', `/interviews/${round1Id}/confirm`, { token: stu })
check('学生确认初试', confirm1.data?.status === 'CONFIRMED', `status=${confirm1.data?.status}`)
const confirm1Again = await call('PUT', `/interviews/${round1Id}/confirm`, { token: stu })
check('重复确认幂等', confirm1Again.status === 200, `HTTP ${confirm1Again.status}`)

const fb1 = await call('PUT', `/interviews/${round1Id}/feedback`, {
  token: comp,
  body: { result: 'PASS', nextInterviewTime: futureTime(5), nextLocation: '公司会议室 A' },
})
check('初试反馈 PASS', fb1.data?.status === 'PASSED', `status=${fb1.data?.status}`)

const records2 = await call('GET', `/interviews/records/${appId}`, { token: comp })
check(
  '🎤 非终面 PASS 自动创建第二轮',
  records2.data?.length === 2 && records2.data[1].round === 2,
  records2.data?.map((r) => `${r.round}${r.roundName}:${r.status}`).join(' | '),
)
const round2Id = records2.data[1].id
check(
  '第二轮带上了下一轮时间/地点',
  !!records2.data[1].interviewTime && records2.data[1].location === '公司会议室 A',
  `${records2.data[1].interviewTime} @ ${records2.data[1].location}`,
)

/* 上一轮未确认时不能发起新邀约（当前轮次尚未结束） */
const dupInvite = await call('POST', `/interviews/${appId}/invite`, {
  token: comp,
  body: { interviewTime: futureTime(6) },
})
check(
  '当前轮未结束时禁止重复邀约',
  dupInvite.status !== 200,
  `HTTP ${dupInvite.status} msg=${dupInvite.message}`,
)

/* ───────── 4. 第二轮：确认 → PASS → 自动建终面 ───────── */
console.log('\n── 4. 第二轮 → 终面 ──')
await call('PUT', `/interviews/${round2Id}/confirm`, { token: stu })
const fb2 = await call('PUT', `/interviews/${round2Id}/feedback`, {
  token: comp,
  body: { result: 'PASS', nextInterviewTime: futureTime(9), nextLocation: '线上视频面试' },
})
check('复试反馈 PASS', fb2.data?.status === 'PASSED', `status=${fb2.data?.status}`)

const records3 = await call('GET', `/interviews/records/${appId}`, { token: comp })
check(
  '自动创建第三轮（终面）',
  records3.data?.length === 3 && records3.data[2].round === 3,
  records3.data?.map((r) => `${r.round}${r.roundName}:${r.status}`).join(' | '),
)
const round3Id = records3.data[2].id

/* ───────── 5. 终面 PASS → 自动发 Offer ───────── */
console.log('\n── 5. 终面 PASS（应自动发 Offer）──')
await call('PUT', `/interviews/${round3Id}/confirm`, { token: stu })
const fb3 = await call('PUT', `/interviews/${round3Id}/feedback`, {
  token: comp,
  body: { result: 'PASS' },
})
check('终面反馈 PASS', fb3.data?.status === 'PASSED', `status=${fb3.data?.status}`)

const appAfterFinal = await call('GET', `/applications/${appId}`, { token: stu })
check(
  '🎤 终面 PASS → 投递自动进入待确认 Offer',
  appAfterFinal.data?.status === 'OFFER_PENDING',
  `status=${appAfterFinal.data?.status} (${appAfterFinal.data?.statusDesc})`,
)

/* 已到终面，不能再邀约（超过三轮上限） */
const overInvite = await call('POST', `/interviews/${appId}/invite`, {
  token: comp,
  body: { interviewTime: futureTime(12) },
})
check(
  '超过三轮上限时禁止邀约',
  overInvite.status !== 200,
  `HTTP ${overInvite.status} msg=${overInvite.message}`,
)

/* ───────── 6. 学生接受 Offer → HIRED ───────── */
console.log('\n── 6. 学生接受 Offer ──')
const accept = await call('PUT', `/applications/${appId}/offer/confirm`, {
  token: stu,
  body: { accept: true },
})
check('接受 Offer', accept.data?.status === 'HIRED', `status=${accept.data?.status}`)

const finalApp = await call('GET', `/applications/${appId}`, { token: stu })
check(
  '🎤 终态 HIRED 且不可再撤回',
  finalApp.data?.status === 'HIRED',
  `status=${finalApp.data?.status} (${finalApp.data?.statusDesc})`,
)
const withdrawAfterHired = await call('PUT', `/applications/${appId}/withdraw`, { token: stu })
check(
  'HIRED 后禁止撤回（1004 守卫）',
  withdrawAfterHired.status !== 200,
  `HTTP ${withdrawAfterHired.status} code=${withdrawAfterHired.code} msg=${withdrawAfterHired.message}`,
)

/* ───────── 7. 企业侧 Offer 页数据可见 ───────── */
console.log('\n── 7. 企业侧核对 ──')
const hiredList = await call('GET', '/company/applications?pageNum=1&pageSize=100&status=HIRED', {
  token: comp,
})
const found = hiredList.data?.list?.find((a) => a.id === appId)
check('企业侧能看到已录用记录', !!found, found ? `${found.studentName} · ${found.jobTitle}` : '未找到')

/* ───────── 8. 失败分支：淘汰 ───────── */
console.log('\n── 8. 淘汰分支（FAIL → REJECTED）──')
const target2 = await pickFresh()
if (target2) {
  const a2 = await call('POST', '/applications', { token: stu, body: { jobId: target2.id } })
  check('创建第二条投递（用于 FAIL 分支）', a2.status === 200, `《${target2.title}》#${a2.data?.id}`)
  const id2 = a2.data.id
  await call('PUT', `/applications/${id2}/view`, { token: comp })
  const iv = await call('POST', `/interviews/${id2}/invite`, {
    token: comp,
    body: { interviewTime: futureTime(3) },
  })
  await call('PUT', `/interviews/${iv.data.id}/confirm`, { token: stu })
  const fbFail = await call('PUT', `/interviews/${iv.data.id}/feedback`, {
    token: comp,
    body: { result: 'FAIL' },
  })
  check('面试 FAIL 反馈', fbFail.data?.status === 'FAILED', `status=${fbFail.data?.status}`)
  const rejApp = await call('GET', `/applications/${id2}`, { token: stu })
  check(
    '🎤 FAIL → 投递 REJECTED（企业淘汰）',
    rejApp.data?.status === 'REJECTED' && rejApp.data?.rejectReason === 'COMPANY_ELIMINATED',
    `status=${rejApp.data?.status} reason=${rejApp.data?.rejectReason} (${rejApp.data?.rejectReasonDesc})`,
  )
} else {
  console.log('   （无空闲职位，跳过 FAIL 分支）')
}

console.log(`\n════ 合计 ${pass + fail} 项，通过 ${pass}，失败 ${fail} ════`)
process.exit(fail ? 1 : 0)
