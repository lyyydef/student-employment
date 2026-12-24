/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 核验本轮新增/修复的前端功能
 *  1. AI 助手浮窗：三端常驻 + 3 条预置提示词 + 真实流式对话 + localStorage 持久化
 *  2. 学生端匹配雷达图：canvas 实际绘制 + 口径说明
 *  3. H5：NoticeBar 滚动公告 + 排序下拉 + 首页搜索词传递
 *  4. 管理端公告字段上限 200/10000
 */
const CDP = process.env.CDP_PORT ?? 9333
const APP = process.env.APP_BASE ?? 'http://localhost:5173'
const API = 'http://localhost:5173/api/v1'

let seq = 0
const pending = new Map()
let ws
const results = []
const check = (name, ok, extra = '') => {
  results.push({ name, ok })
  console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`)
}
const send = (m, p = {}, sid) => {
  const id = ++seq
  return new Promise((res, rej) => {
    const t = setTimeout(() => {
      if (pending.has(id)) {
        pending.delete(id)
        rej(new Error(`CDP timeout: ${m}`))
      }
    }, 30000)
    pending.set(id, {
      resolve: (v) => {
        clearTimeout(t)
        res(v)
      },
      reject: (e) => {
        clearTimeout(t)
        rej(e)
      },
    })
    ws.send(JSON.stringify({ id, method: m, params: p, ...(sid ? { sessionId: sid } : {}) }))
  })
}

const version = await (await fetch(`http://127.0.0.1:${CDP}/json/version`)).json()
ws = new WebSocket(version.webSocketDebuggerUrl)
await new Promise((r, j) => {
  ws.onopen = r
  ws.onerror = j
})
ws.onmessage = (ev) => {
  const m = JSON.parse(ev.data)
  if (m.id && pending.has(m.id)) {
    const { resolve, reject } = pending.get(m.id)
    pending.delete(m.id)
    m.error ? reject(new Error(JSON.stringify(m.error))) : resolve(m.result)
  }
}
const { targetId } = await send('Target.createTarget', { url: 'about:blank' })
const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true })
const S = (m, p) => send(m, p, sessionId)
await S('Page.enable')
await S('Runtime.enable')
const ev = async (e) => {
  const r = await S('Runtime.evaluate', { expression: e, awaitPromise: true, returnByValue: true })
  if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? 'eval')
  return r.result.value
}
const wait = (ms) => new Promise((r) => setTimeout(r, ms))
const json = async (e) => JSON.parse(await ev(`JSON.stringify(${e})`))
const waitFor = async (sel, ms = 15000) => {
  const t0 = Date.now()
  while (Date.now() - t0 < ms) {
    try {
      if (await ev(`!!document.querySelector(${JSON.stringify(sel)})`)) return true
    } catch {
      /* retry */
    }
    await wait(300)
  }
  return false
}

// 取学生 token 注入
const stuLogin = await (
  await fetch(`${API}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'student1', password: '123456' }),
  })
).json()
const stu = stuLogin.data
const assistantHistoryKey = `ai-assistant-history:${stu.user.roleKey}:${stu.user.id}`

console.log('\n──── 1. AI 助手浮窗（三端常驻）────')
await S('Page.navigate', { url: `${APP}/login` })
await wait(2600)
/**
 * ⚠️ 先清掉上一轮遗留的 AI 对话历史：
 *    账号的助手历史是持久化的，残留历史会让面板直接进"消息流"状态，
 *    于是「3 条预置提示词」根本不会渲染 → 断言拿到 0 条而失败（踩过一次）。
 */
await ev(`
  (() => {
    localStorage.removeItem(${JSON.stringify(assistantHistoryKey)});
    localStorage.setItem('accessToken', ${JSON.stringify(stu.accessToken)});
    localStorage.setItem('refreshToken', ${JSON.stringify(stu.refreshToken)});
    localStorage.setItem('user', ${JSON.stringify(JSON.stringify(stu.user))});
    return true;
  })()
`)
await S('Page.navigate', { url: `${APP}/student/dashboard` })
await wait(3500)
const fab = await json(`{
  exists: !!document.querySelector('.ai-fab'),
  label: document.querySelector('.ai-fab-label')?.textContent?.trim() ?? '',
  visible: document.querySelector('.ai-fab') ? getComputedStyle(document.querySelector('.ai-fab')).display !== 'none' : false
}`)
check('浮窗按钮存在且可见', fab.exists && fab.visible, `文案="${fab.label}"`)

// 打开面板 → 3 条预置
await ev(`(() => { document.querySelector('.ai-fab').click(); return true })()`)
await wait(700)
const panel = await json(`{
  open: !!document.querySelector('.ai-panel'),
  presets: document.querySelectorAll('.ai-preset').length,
  presetLabels: [...document.querySelectorAll('.ai-preset b')].map(e => e.textContent.trim()),
  hasInput: !!document.querySelector('.ai-input')
}`)
check('面板可打开', panel.open)
check('3 条预置场景提示词', panel.presets === 3, panel.presetLabels.join(' / '))
check('输入框存在', panel.hasInput)

// 切换路由后面板状态保持（三端常驻验证：实例未被重建）
await ev(`(() => { document.querySelector('.ai-head-actions .ai-icon-btn:last-child').click(); return true })()`)
await wait(400)
await S('Page.navigate', { url: `${APP}/student/jobs` })
await wait(3000)
const stillThere = await json(`{ fab: !!document.querySelector('.ai-fab'), panel: !!document.querySelector('.ai-panel') }`)
check('跨路由后浮窗仍在（常驻）', stillThere.fab, `panel=${stillThere.panel}`)

// 真实调用 AI（点第一条预置）→ 观察流式与 provider 徽章
console.log('   · 发起一次真实 AI 对话（点预置提示词）…')
await ev(`(() => { document.querySelector('.ai-fab').click(); return true })()`)
await wait(600)
await ev(`(() => { document.querySelector('.ai-preset').click(); return true })()`)
await wait(1200)
const streaming = await json(`{
  bubbles: document.querySelectorAll('.ai-msg').length,
  providers: document.querySelector('.ai-provider')?.textContent?.trim() ?? '',
  replyLen: (document.querySelector('.ai-msg.assistant .ai-bubble')?.textContent ?? '').length
}`)
console.log(`      首帧后：气泡=${streaming.bubbles} provider="${streaming.providers}" 回复长度=${streaming.replyLen}`)
// 等流式结束（最多 60s）
let done = false
for (let i = 0; i < 60; i++) {
  await wait(1000)
  const s = await json(`{
    len: (document.querySelector('.ai-msg.assistant .ai-bubble')?.textContent ?? '').length,
    hasStop: !!document.querySelector('.ai-foot-bar .el-button:not(.el-button--primary)')
  }`)
  if (s.len > 0 && !s.hasStop) {
    done = true
    break
  }
}
const final = await json(`{
  reply: (document.querySelector('.ai-msg.assistant .ai-bubble')?.textContent ?? '').slice(0, 80),
  replyLen: (document.querySelector('.ai-msg.assistant .ai-bubble')?.textContent ?? '').length,
  provider: document.querySelector('.ai-provider')?.textContent?.trim() ?? '',
  stored: !!localStorage.getItem(${JSON.stringify(assistantHistoryKey)})
}`)
check('🎤 AI 助手真实流式回复', done && final.replyLen > 20, `长度 ${final.replyLen}，provider="${final.provider}"`)
check('对话已持久化到 localStorage', final.stored)
console.log(`      回复预览：${final.reply.replace(/\n/g, ' ')}…`)

// 刷新页面后历史仍在
await S('Page.navigate', { url: `${APP}/student/dashboard` })
await wait(3000)
await ev(`(() => { document.querySelector('.ai-fab').click(); return true })()`)
await wait(700)
const restored = await json(`{
  msgs: document.querySelectorAll('.ai-msg').length,
  presetsShown: document.querySelectorAll('.ai-preset').length
}`)
check('刷新后对话历史恢复（持久化生效）', restored.msgs >= 2 && restored.presetsShown === 0, `${restored.msgs} 条消息`)

console.log('\n──── 2. 匹配雷达图 ────')
await S('Page.navigate', { url: `${APP}/student/match` })
await wait(4000)
await waitFor('.chart-card canvas', 8000)
const radar = await json(`{
  path: location.pathname,
  hasChartCard: !!document.querySelector('.chart-card'),
  title: document.querySelector('.chart-card .head b')?.textContent?.trim() ?? '',
  canvases: document.querySelectorAll('.chart-card canvas').length,
  hasNote: !!document.querySelector('.radar-note'),
  noteText: (document.querySelector('.radar-note')?.textContent ?? '').slice(0, 60)
}`)
check('雷达图卡片渲染', radar.hasChartCard && radar.canvases >= 1, `标题="${radar.title}" canvas=${radar.canvases}`)
check('雷达图口径说明存在（诚实标注）', radar.hasNote, radar.noteText.replace(/\s+/g, ' ') + '…')
const painted = await ev(`
  (() => {
    const c = document.querySelector('.chart-card canvas');
    if (!c) return 0;
    const ctx = c.getContext('2d');
    const d = ctx.getImageData(0, 0, Math.min(c.width, 240), Math.min(c.height, 240)).data;
    let n = 0;
    for (let i = 3; i < d.length; i += 4) if (d[i] !== 0) { n++; break; }
    return n;
  })()
`)
check('🎤 雷达图实际绘制（canvas 非空白）', painted >= 1)

console.log('\n──── 3. H5 三项交互 ────')
await S('Emulation.setUserAgentOverride', {
  userAgent:
    'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1',
  platform: 'iPhone',
})
await S('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 3, mobile: true })
await S('Page.navigate', { url: `${APP}/m/home` })
await wait(3500)
const mHome = await json(`{
  path: location.pathname,
  hasNoticeBar: !!document.querySelector('.van-notice-bar'),
  noticeText: (document.querySelector('.van-notice-bar')?.textContent ?? '').slice(0, 50),
  searchInput: !!document.querySelector('.van-search input'),
  searchReadonly: document.querySelector('.van-search input')?.readOnly ?? null
}`)
check('H5 NoticeBar 滚动公告', mHome.hasNoticeBar, mHome.noticeText.replace(/\s+/g, ' '))
check('H5 首页搜索框可输入（非只读）', mHome.searchInput && mHome.searchReadonly === false)

// 输入关键词并回车 → 应带 kw 跳到列表页
/**
 * ⚠️ 这一段容易踩 CDP 的坑：点击/回车会触发**路由跳转**，
 *    而 evaluate 若正好跨在导航边界上，执行上下文会被销毁，
 *    CDP 回一个 `Inspected target navigated or closed` 错误（-32000）。
 *    所以这里：① 用 try/catch 兜住；② 不依赖 evaluate 的返回值，
 *    而是**跳转后再重新查询** location，这样更稳。
 */
let searchJump = ''
try {
  await ev(`
    (() => {
      const input = document.querySelector('.van-search input');
      const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
      setter.call(input, 'Java');
      input.dispatchEvent(new Event('input', { bubbles: true }));
      return true;
    })()
  `)
  await wait(400)
  await ev(`
    (() => {
      const input = document.querySelector('.van-search input');
      input.dispatchEvent(new KeyboardEvent('keypress', { key: 'Enter', keyCode: 13, bubbles: true }));
      return true;
    })()
  `)
} catch (e) {
  console.log(`      （触发跳转时的 CDP 竞态，已忽略：${String(e.message).slice(0, 60)}）`)
}
await wait(2500)
try {
  searchJump = String(await ev('location.pathname + location.search'))
} catch {
  searchJump = ''
  await wait(1500)
  try {
    searchJump = String(await ev('location.pathname + location.search'))
  } catch {
    /* 放弃 */
  }
}
check('🎤 首页搜索词传递到列表页（?kw=Java）', searchJump.includes('/m/jobs') && searchJump.includes('kw=Java'), searchJump || '(无法读取 location)')

await waitFor('.van-dropdown-menu', 6000)
const mJobs = await json(`{
  hasDropdown: !!document.querySelector('.van-dropdown-menu'),
  hasSticky: !!document.querySelector('.van-sticky'),
  keyword: document.querySelector('.van-search input')?.value ?? '',
  options: [...document.querySelectorAll('.van-dropdown-menu__title')].map(e => e.textContent.trim())
}`)
check('H5 排序下拉存在', mJobs.hasDropdown, mJobs.options.join(' / '))
check('H5 排序栏吸顶（van-sticky）', mJobs.hasSticky)
check('列表页回填了首页传来的关键词', mJobs.keyword === 'Java', `keyword="${mJobs.keyword}"`)

// 切换排序 → 应重置重拉，且顺序**确实按薪资变化**（只写"重置"会漏掉排序没生效的情况）
const sortSwitch = await ev(`
  (async () => {
    window.scrollTo(0, 0);
    const readSalaries = () => [...document.querySelectorAll('.jc-salary')].map(e => e.textContent.trim());
    const before = readSalaries();
    const title = document.querySelector('.van-dropdown-menu__title');
    title.click();
    await new Promise(r => setTimeout(r, 800));
    const opts = [...document.querySelectorAll('.van-dropdown-item .van-cell')];
    const salary = opts.find(o => o.textContent.includes('薪资'));
    if (!salary) return JSON.stringify({ ok: false, reason: '未找到薪资选项', opts: opts.map(o=>o.textContent.trim()) });
    salary.click();
    await new Promise(r => setTimeout(r, 3000));
    const after = readSalaries();
    return JSON.stringify({ ok: true, before, after, count: after.length });
  })()
`)
const ss = JSON.parse(sortSwitch)
/** 把 "10k-15k" 解析成下界数字，用于验证降序 */
const lo = (s) => Number(String(s).match(/(\\d+)/)?.[1] ?? 0)
const afterNums = ss.ok ? ss.after.map(lo) : []
const descending = afterNums.every((v, i) => i === 0 || v <= afterNums[i - 1])
check(
  '🎤 切换排序后列表重置且按薪资降序',
  ss.ok && ss.count > 0 && descending,
  ss.ok
    ? `条数=${ss.count} 薪资序列=${ss.after.join(' / ')} → 降序=${descending}`
    : ss.reason,
)

await S('Emulation.clearDeviceMetricsOverride')
await S('Emulation.setUserAgentOverride', { userAgent: '' })

console.log('\n──── 4. 管理端公告字段上限 ────')
await S('Page.navigate', { url: `${APP}/admin/settings` })
await wait(3200)
const adminLogin = await (
  await fetch(`${API}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'admin', password: '123456' }),
  })
).json()
await ev(`
  (() => {
    localStorage.setItem('accessToken', ${JSON.stringify(adminLogin.data.accessToken)});
    localStorage.setItem('refreshToken', ${JSON.stringify(adminLogin.data.refreshToken)});
    localStorage.setItem('user', ${JSON.stringify(JSON.stringify(adminLogin.data.user))});
    return true;
  })()
`)
await S('Page.navigate', { url: `${APP}/admin/settings` })
await wait(3500)
const limits = await json(`{
  title: [...document.querySelectorAll('.panel input')].find(i => i.placeholder && i.placeholder.includes('公告标题'))?.maxLength ?? null,
  content: document.querySelector('.panel textarea')?.maxLength ?? null
}`)
check('公告标题上限 200', limits.title === 200, `maxlength=${limits.title}`)
check('公告内容上限 10000', limits.content === 10000, `maxlength=${limits.content}`)

const failed = results.filter((r) => !r.ok)
console.log(`\n════ 合计 ${results.length} 项，通过 ${results.length - failed.length}，失败 ${failed.length} ════`)
failed.forEach((f) => console.log('  - ' + f.name))
await send('Target.closeTarget', { targetId })
ws.close()
process.exit(failed.length ? 1 : 0)
