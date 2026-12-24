/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 验证门户导航高亮：三个路由下应「有且仅有一个」菜单项高亮
 *   /         → 首页
 *   /jobs     → 职位大厅
 *   /jobs/1   → 职位大厅（详情页也应归属职位大厅）
 */
const CDP = 9333
const APP = 'http://localhost:5173'

let seq = 0
const pending = new Map()
let ws
const send = (m, p = {}, sid) => {
  const id = ++seq
  return new Promise((res, rej) => {
    const t = setTimeout(() => { if (pending.has(id)) { pending.delete(id); rej(new Error('timeout ' + m)) } }, 30000)
    pending.set(id, { resolve: (v) => { clearTimeout(t); res(v) }, reject: (e) => { clearTimeout(t); rej(e) } })
    ws.send(JSON.stringify({ id, method: m, params: p, ...(sid ? { sessionId: sid } : {}) }))
  })
}
const ver = await (await fetch(`http://127.0.0.1:${CDP}/json/version`)).json()
ws = new WebSocket(ver.webSocketDebuggerUrl)
await new Promise((r, j) => { ws.onopen = r; ws.onerror = j })
ws.onmessage = (e) => {
  const m = JSON.parse(e.data)
  if (m.id && pending.has(m.id)) { const p = pending.get(m.id); pending.delete(m.id); m.error ? p.reject(new Error(JSON.stringify(m.error))) : p.resolve(m.result) }
}
const { targetId } = await send('Target.createTarget', { url: 'about:blank' })
const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true })
const S = (m, p) => send(m, p, sessionId)
await S('Page.enable'); await S('Runtime.enable')
const ev = async (e) => (await S('Runtime.evaluate', { expression: e, awaitPromise: true, returnByValue: true })).result.value
const wait = (ms) => new Promise((r) => setTimeout(r, ms))
const json = async (e) => JSON.parse(await ev(`JSON.stringify(${e})`))

let pass = 0, fail = 0
const check = (name, ok, extra = '') => { ok ? pass++ : fail++; console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`) }

/** 等元素渲染出来：Vite 首次编译页面 chunk 有秒级延迟（踩过） */
const waitFor = async (sel, timeoutMs = 20000) => {
  const t0 = Date.now()
  while (Date.now() - t0 < timeoutMs) {
    if (await ev(`!!document.querySelector(${JSON.stringify(sel)})`)) return true
    await wait(400)
  }
  return false
}

// 找一个真实存在的职位 id
const jobs = await (await fetch(`${APP}/api/v1/jobs?pageNum=1&pageSize=1`)).json()
const jobId = jobs.data?.list?.[0]?.id
console.log(`使用职位 id = ${jobId}\n`)

const cases = [
  { path: '/', want: '首页' },
  { path: '/jobs', want: '职位大厅' },
  { path: `/jobs/${jobId}`, want: '职位大厅' },
]

for (const c of cases) {
  await S('Page.navigate', { url: `${APP}${c.path}` })
  // ⚠️ 必须等导航渲染：Home.vue / PortalJobs.vue 是独立 chunk，
  //    冷启动时要等 Vite 编译完才出现，固定 sleep 会偶发拿不到元素
  const rendered = await waitFor('.nav a')
  if (!rendered) {
    check(`${c.path} → 唯一高亮应为「${c.want}」`, false, '导航未渲染（等待超时）')
    continue
  }
  const info = await json(`{
    path: location.pathname,
    items: [...document.querySelectorAll('.nav a')].map(a => ({
      text: a.textContent.trim(),
      active: a.classList.contains('is-active'),
      routerActive: a.classList.contains('router-link-active')
    }))
  }`)
  const active = info.items.filter((i) => i.active).map((i) => i.text)
  const ok = active.length === 1 && active[0] === c.want
  check(
    `${c.path} → 唯一高亮应为「${c.want}」`,
    ok,
    `实际=[${active.join(',') || '无'}] | is-active=${info.items.map((i) => i.text + ':' + i.active).join(' ')}` +
      ` | router-link-active=${info.items.map((i) => i.text + ':' + i.routerActive).join(' ')}`,
  )
}

// 样式生效性：用**真实设计 Token** 断言，不硬编码色值
await S('Page.navigate', { url: `${APP}/jobs` })
await waitFor('.nav a')
await wait(600)
const style = await json(`{
  primaryToken: getComputedStyle(document.documentElement).getPropertyValue('--primary').trim(),
  items: [...document.querySelectorAll('.nav a')].map(a => ({
    text: a.textContent.trim(),
    active: a.classList.contains('is-active'),
    color: getComputedStyle(a).color,
    weight: getComputedStyle(a).fontWeight,
    border: getComputedStyle(a).borderBottomColor
  }))
}`)
console.log(`\n设计 Token --primary = ${style.primaryToken}`)
style.items.forEach((i) => console.log(`   ${i.text}: active=${i.active} color=${i.color} weight=${i.weight} border=${i.border}`))

const home = style.items.find((i) => i.text === '首页')
const job = style.items.find((i) => i.text === '职位大厅')

/** #2563eb → rgb(37, 99, 235)，从 token 反推期望值，避免硬编码过时色值 */
const hexToRgb = (h) => {
  const m = /^#?([0-9a-f]{6})$/i.exec(h.trim())
  if (!m) return null
  const n = parseInt(m[1], 16)
  return `rgb(${(n >> 16) & 255}, ${(n >> 8) & 255}, ${n & 255})`
}
const expectRgb = hexToRgb(style.primaryToken)
console.log(`   Token 期望 rgb = ${expectRgb}`)

check('首页在 /jobs 上无高亮描边', home && home.border !== job.border, `home=${home?.border} job=${job?.border}`)
check(
  '职位大厅高亮色 == --primary Token',
  !!expectRgb && job?.border === expectRgb,
  `border=${job?.border} 期望=${expectRgb}`,
)
check('职位大厅高亮加粗', job?.weight === '600', `weight=${job?.weight}`)

console.log(`\n════ 合计 ${pass + fail} 项，通过 ${pass}，失败 ${fail} ════`)
await send('Target.closeTarget', { targetId })
ws.close()
process.exit(fail ? 1 : 0)
