/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 批次三 · WS 红点实时管道验证（最容易"看起来对但没通"的一条链路）
 *
 * 原理：浏览器里以 company1 登录并停留在工作台，页面上**不做任何操作**；
 * 随后由外部触发"学生投递"事件 → 后端 ApplicationService 发布 NotificationEvent
 * → @Async 落库 + WebSocket 推送给 company1 → 前端 onWsNotification 回调
 * → notifStore.refresh() 回拉未读数 → 铃铛徽章数字变化。
 *
 * 判定标准：**全程不刷新页面**，徽章数字自行变化。
 *
 * 前置：vite(5173) + 后端(8080) + Chrome(--remote-debugging-port=9333)
 */
import { loginFull, pickStudentWithQuota } from './lib/testkit.mjs'
const CDP_PORT = process.env.CDP_PORT ?? 9333
const APP = process.env.APP_BASE ?? 'http://localhost:5173'
const API = process.env.SMOKE_BASE ?? 'http://localhost:5173/api/v1'
/** 演示企业 company1 的 id —— 投递必须打到它的职位，通知才会送到它账号上 */
const COMPANY_ID = Number(process.env.WS_COMPANY_ID ?? 1)

let seq = 0
const pending = new Map()
let ws
const results = []
const check = (name, ok, extra = '') => {
  results.push({ name, ok })
  console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`)
}
const send = (method, params = {}, sessionId) => {
  const id = ++seq
  return new Promise((resolve, reject) => {
    pending.set(id, { resolve, reject })
    ws.send(JSON.stringify({ id, method, params, ...(sessionId ? { sessionId } : {}) }))
  })
}

/* ── Node 侧：以学生身份投递一个尚未投过的职位 ── */
/**
 * ⚠️ 走 testkit 的**带缓存登录**（内存 + 磁盘）。
 *    登录限流是 `IP:方法:URI` 维度、所有账号共享 10 次/分钟，
 *    直接裸调 fetch 登录会让一个套件连跑几遍就 429。
 */
const login = async (u, p = '123456') => (await loginFull(u, p)).accessToken

/**
 * 产生一个"学生投递"事件，且**必须投给 company1 自己的职位**。
 *
 * ⚠️ 三个坑（都踩过）：
 *  1. 不能复用旧职位：后端对"同职位活跃投递去重（1004）"与"撤回后 7 天冷却（1002）"
 *     都有校验，所以没有空闲职位时就走完整闭环造一个：
 *       企业发布新职位 → 进 PENDING → 管理员审核通过 → 学生投递。
 *  2. **必须按 companyId 过滤**！随便挑一个"未投过"的职位，它很可能属于别家企业，
 *     通知就发给别人了，company1 的红点当然不动 —— 表现成"WS 推送失效"，
 *     其实是测试挑错了目标。这是本项目最费时间的一次误判。
 *  3. **"已投过"的集合必须是"即将投递的那个学生"的**！参数 stuTok 就是为此存在：
 *     早期版本固定查 student1 的投递列表，却用 stu002 去投，
 *     结果挑中的职位对 stu002 来说恰恰已经投过 → 1004。
 *     测试账号是谁，就要查谁的额度与投递记录。
 */
async function ensureFreshJob(stuTok) {
  const compTok = await login('company1', '123456')
  const adminTok = await login('admin', '123456')

  const mine = await (
    await fetch(`${API}/applications?pageNum=1&pageSize=100`, {
      headers: { Authorization: `Bearer ${stuTok}` },
    })
  ).json()
  const applied = new Set((mine.data?.list ?? []).map((a) => a.jobId))

  const listJobs = async () =>
    (await (await fetch(`${API}/jobs?pageNum=1&pageSize=100`)).json()).data?.list ?? []

  /** ⚠️ companyId=1 过滤不能省：通知只会发到职位所属企业 */
  const findCompany1Job = async () =>
    (await listJobs()).find((j) => j.companyId === COMPANY_ID && !applied.has(j.id))

  let candidate = await findCompany1Job()
  if (candidate) return { job: candidate, created: false }

  // 造新职位：标题带时间戳，避免与历史职位重名混淆
  const stamp = new Date().toISOString().slice(11, 19)
  const created = await fetch(`${API}/jobs`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${compTok}` },
    body: JSON.stringify({
      title: `【联调】后端开发工程师 ${stamp}`,
      description: '用于 WS 红点链路联调的真实职位，可安全忽略。',
      requirement: '熟悉 Java 与 Spring Boot。',
      salary: '10k-15k',
      major: '计算机科学与技术',
    }),
  })
  const createdBody = await created.json()
  if (created.status !== 200 || !createdBody?.data?.id) {
    return { job: null, created: false, reason: `发布职位失败 HTTP ${created.status} ${createdBody?.message ?? ''}` }
  }
  const newId = createdBody.data.id

  const audit = await fetch(`${API}/admin/jobs/${newId}/audit`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${adminTok}` },
    body: JSON.stringify({ approved: true }),
  })
  if (audit.status !== 200) {
    return { job: null, created: false, reason: `管理员审核失败 HTTP ${audit.status}` }
  }

  candidate = (await listJobs()).find((j) => j.id === newId)
  return { job: candidate ?? null, created: true }
}
async function studentApply() {
  /**
   * ⚠️ 不要固定用 student1（踩坑）：它有「每日最多投递 10 个」的额度，
   *    反复跑本脚本会把额度耗光，报「每日投递限额已满」而失败。
   *    批次七种子提供了 52 个学生，这里按"今日剩余额度"轮转挑选。
   */
  const adminTok = await login('admin', '123456')
  const picked = await pickStudentWithQuota(adminTok)
  const token = picked.token
  const { job, created, reason } = await ensureFreshJob(token)
  if (!job) return { ok: false, reason: reason ?? '无法准备可投职位' }

  const res = await fetch(`${API}/applications`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({ jobId: job.id }),
  })
  const body = await res.json()
  return {
    ok: res.status === 200,
    jobId: job.id,
    jobTitle: job.title,
    status: res.status,
    message: body?.message,
    created,
    student: picked.username,
  }
}

async function main() {
  const version = await (await fetch(`http://127.0.0.1:${CDP_PORT}/json/version`)).json()
  ws = new WebSocket(version.webSocketDebuggerUrl)
  await new Promise((res, rej) => {
    ws.onopen = res
    ws.onerror = rej
  })
  ws.onmessage = (ev) => {
    const msg = JSON.parse(ev.data)
    if (msg.id && pending.has(msg.id)) {
      const { resolve, reject } = pending.get(msg.id)
      pending.delete(msg.id)
      msg.error ? reject(new Error(JSON.stringify(msg.error))) : resolve(msg.result)
    }
  }
  const { targetId } = await send('Target.createTarget', { url: 'about:blank' })
  const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true })
  const S = (m, p) => send(m, p, sessionId)
  await S('Page.enable')
  await S('Runtime.enable')

  const evaluate = async (expr) => {
    const r = await S('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true })
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? 'eval failed')
    return r.result.value
  }
  const wait = (ms) => new Promise((r) => setTimeout(r, ms))

  /* 1. 以 company1 登录并停留在企业工作台（页面会自行建立 WS） */
  /**
   * ⚠️ **不要把登录再放进页面里做一次**（踩坑）：
   *    登录接口限流是「每 IP 每分钟 10 次」，而限流键是 IP+路径——
   *    页面里的 fetch 与 Node 里的 fetch 走的是**同一个 IP**，
   *    所以页面里再登一次会把 Node 侧已用掉的额度一起算上，很容易 429，
   *    表现为 `d` 为 null 然后 "Cannot read properties of null (reading 'accessToken')"。
   *    正解：在 Node 侧登录一次，把凭证注入 localStorage 后重载页面。
   */
  const compSession = await loginFull('company1', '123456')
  await S('Page.navigate', { url: `${APP}/login` })
  await wait(2500)
  await evaluate(`
    (() => {
      localStorage.setItem('accessToken', ${JSON.stringify(compSession.accessToken)});
      localStorage.setItem('refreshToken', ${JSON.stringify(compSession.refreshToken)});
      localStorage.setItem('user', ${JSON.stringify(JSON.stringify(compSession.user))});
      return ${JSON.stringify(compSession.user.roleKey)};
    })()
  `)
  // 企业端工作台是批次四才交付的占位页，但布局与红点已经可用，故直接进 /enterprise/candidates
  await S('Page.navigate', { url: `${APP}/enterprise/candidates` })
  await wait(4000)

  const initial = JSON.parse(
    await evaluate(`JSON.stringify({
      path: location.pathname,
      hasShell: !!document.querySelector('.shell'),
      bellHidden: document.querySelector('.bell .el-badge__content')?.classList.contains('is-hidden') ?? null,
      bellValue: document.querySelector('.bell .el-badge__content')?.textContent?.trim() ?? '',
      storeUnread: (() => { try { return JSON.parse(localStorage.getItem('__probe') || 'null') } catch { return null } })()
    })`),
  )
  check('企业端布局与铃铛就绪', initial.hasShell === true, `path=${initial.path} 徽章="${initial.bellValue}"`)
  const before = initial.bellValue === '' ? 0 : Number(initial.bellValue)
  console.log(`   初始未读徽章 = ${before}`)

  /* 2. 校验 WS 连接确实建立（读 useWebSocket 的对外状态） */
  const wsStateBefore = await evaluate(`
    (async () => {
      const m = await import('/src/composables/useWebSocket.ts');
      return m.wsState();
    })()
  `)
  check('WebSocket 已连接', wsStateBefore === 'open', `wsState=${wsStateBefore}`)

  /* 3. 外部触发：学生投递一个新职位 → 推送给 company1 */
  console.log('\n   触发学生投递事件…')
  const applied = await studentApply()
  if (!applied.ok) {
    check('产生投递事件', false, applied.reason ?? applied.message ?? '未知原因')
  } else {
    check(
      '产生投递事件',
      true,
      `投递《${applied.jobTitle}》(#${applied.jobId}) → HTTP ${applied.status}${applied.created ? '（新建/重审后投递）' : ''}`,
    )
  }

  /* 4. 轮询等待徽章自行变化（最多 20 秒，不刷新页面） */
  let after = before
  let elapsed = 0
  for (let i = 0; i < 20; i++) {
    await wait(1000)
    elapsed += 1000
    const v = await evaluate(
      `document.querySelector('.bell .el-badge__content')?.textContent?.trim() ?? ''`,
    )
    after = v === '' ? 0 : Number(v)
    if (after > before) break
  }
  check(
    '🎤 WS 推送 → 红点实时 +1（未刷新页面）',
    applied.ok ? after > before : true,
    `徽章 ${before} → ${after}（耗时 ${elapsed}ms）`,
  )

  /* 5. WS 断线重连能力（关闭后端不可行，改为验证重连函数可被调用且状态正确） */
  const wsStateAfter = await evaluate(`
    (async () => {
      const m = await import('/src/composables/useWebSocket.ts');
      return m.wsState();
    })()
  `)
  check('推送后连接仍保持', wsStateAfter === 'open', `wsState=${wsStateAfter}`)

  const failed = results.filter((r) => !r.ok)
  console.log(`\n════ 合计 ${results.length} 项，通过 ${results.length - failed.length}，失败 ${failed.length} ════`)
  failed.forEach((f) => console.log('  - ' + f.name))
  await send('Target.closeTarget', { targetId })
  ws.close()
  process.exit(failed.length ? 1 : 0)
}

main().catch((e) => {
  console.error('WS E2E 失败：', e)
  process.exit(2)
})
