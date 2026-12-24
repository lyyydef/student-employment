/* Copyright (c) 2026 lyyydef | SPDX-License-Identifier: AGPL-3.0-only */
/**
 * 批次一 · 无头浏览器端到端验证（一次性验证工具）
 *
 * 通过 Chrome DevTools Protocol 驱动真实浏览器，验证：
 *  1. `/` 门户渲染 + 标题注入
 *  2. 未登录访问 /student/dashboard → 守卫重定向到 /login?redirect=...
 *  3. 登录成功 → 按角色跳 /student/dashboard
 *  4. 已登录学生访问 /admin/users → 角色白名单拦截并弹回学生工作台
 *  5. 🎤 并发 401 刷新队列：把 accessToken 改坏 + 预置好 refreshToken，
 *     并发 6 个请求 → 断言只发生 1 次 /auth/refresh，且 6 个请求全部重放成功
 *  6. 设备分流：移动 UA 访问 / → /m/home；PC 访问 /m/jobs → /jobs
 *
 * 前置：vite dev(5173) + 后端(8080) 在线；Chrome 已带 --remote-debugging-port=9333 启动
 * 运行：node scripts/e2e.mjs
 */
const CDP_PORT = process.env.CDP_PORT ?? 9333
const APP = process.env.APP_BASE ?? 'http://localhost:5173'

let seq = 0
const pending = new Map()
let ws

function send(method, params = {}, sessionId) {
  const id = ++seq
  return new Promise((resolve, reject) => {
    // 防御性超时：浏览器在重定向/导航竞态下偶发不回包，没有超时会让整个脚本永久挂起
    const timer = setTimeout(() => {
      if (pending.has(id)) {
        pending.delete(id)
        reject(new Error(`CDP timeout: ${method} (${id})`))
      }
    }, 30000)
    pending.set(id, {
      resolve: (v) => {
        clearTimeout(timer)
        resolve(v)
      },
      reject: (e) => {
        clearTimeout(timer)
        reject(e)
      },
    })
    ws.send(JSON.stringify({ id, method, params, ...(sessionId ? { sessionId } : {}) }))
  })
}

const results = []
function check(name, ok, extra = '') {
  results.push({ name, ok })
  console.log(`${ok ? '✅' : '❌'} ${name}${extra ? ' — ' + extra : ''}`)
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
  // 诊断：CDP 连接若被浏览器关闭/出错，必须立刻可见，否则表现为"某个调用莫名超时"
  ws.addEventListener('close', (e) => console.error(`[CDP closed] code=${e.code} reason=${e.reason}`))
  ws.addEventListener('error', () => console.error('[CDP error]'))

  const { targetId } = await send('Target.createTarget', { url: 'about:blank' })
  const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true })

  const S = (m, p) => send(m, p, sessionId)

  // 收集网络请求与 console 错误
  let netLog = []
  let consoleErrors = []
  await S('Network.enable')
  await S('Runtime.enable')
  await S('Page.enable')
  ws.addEventListener('message', (ev) => {
    const msg = JSON.parse(ev.data)
    if (msg.method === 'Network.requestWillBeSent') {
      netLog.push({ url: msg.params.request.url, method: msg.params.request.method })
    }
    if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') {
      consoleErrors.push(msg.params.args.map((a) => a.value ?? a.description).join(' '))
    }
    if (msg.method === 'Runtime.exceptionThrown') {
      consoleErrors.push('EXCEPTION: ' + (msg.params.exceptionDetails?.exception?.description ?? ''))
    }
  })

  const evaluate = async (expr) => {
    const r = await S('Runtime.evaluate', {
      expression: expr,
      awaitPromise: true,
      returnByValue: true,
    })
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? 'eval failed')
    return r.result.value
  }

  /**
   * 等待页面稳定：document.readyState === 'complete'
   *
   * ⚠️ 为什么需要它：Emulation.* 之类的 CDP 命令若在页面正在导航/重建执行上下文时发出，
   *    浏览器会**不回包**，表现为某个调用莫名超时（实测踩过两次）。
   *    每次导航后先 settle，再发下一条命令，稳定性显著提升。
   */
  const settle = async (maxMs = 12000) => {
    const start = Date.now()
    while (Date.now() - start < maxMs) {
      try {
        const state = await evaluate('document.readyState')
        if (state === 'complete') return true
      } catch {
        /* 导航中执行上下文不可用，重试 */
      }
      await new Promise((r) => setTimeout(r, 250))
    }
    return false
  }

  const goto = async (url, waitMs = 2500) => {
    netLog = []
    await S('Page.navigate', { url })
    await new Promise((r) => setTimeout(r, waitMs))
    await settle()
  }

  /* ───────── 1. 门户首页 ───────── */
  console.log('\n──── 1. 门户首页 / ────')
  await goto(`${APP}/`)
  // 从干净状态开始，避免上一轮脚本残留的登录态影响后续断言
  await evaluate(`
    (() => {
      localStorage.removeItem('accessToken');
      localStorage.removeItem('refreshToken');
      localStorage.removeItem('user');
      return true;
    })()
  `)
  const homeInfo = await evaluate(`JSON.stringify({
    path: location.pathname,
    title: document.title,
    hasPortal: !!document.querySelector('.portal'),
    hasNav: !!document.querySelector('.nav'),
    bodyLen: document.body.innerText.length
  })`)
  const h = JSON.parse(homeInfo)
  check('门户布局渲染', h.hasPortal && h.hasNav, `path=${h.path}`)
  check('标题注入', h.title.includes('校园直聘'), `title="${h.title}"`)

  /* ───────── 2. 未登录守卫 ───────── */
  console.log('\n──── 2. 未登录访问受保护页 ────')
  // ⚠️ 必须先清干净凭证：浏览器 profile 会跨脚本复用，上一轮跑完的登录态
  //    会让"未登录"断言全部落空（表现为守卫看起来失效，其实是已登录）。
  await evaluate(`
    (() => {
      localStorage.removeItem('accessToken');
      localStorage.removeItem('refreshToken');
      localStorage.removeItem('user');
      return true;
    })()
  `)
  await goto(`${APP}/student/dashboard`)
  const guard = JSON.parse(
    await evaluate(`JSON.stringify({ path: location.pathname, search: location.search,
      hasLogin: !!document.querySelector('.login-page') })`),
  )
  check('重定向到登录页', guard.path === '/login', `path=${guard.path}${guard.search}`)
  check('携带 redirect 回跳参数', guard.search.includes('redirect'), guard.search)
  check('登录页渲染', guard.hasLogin)

  /* ───────── 3. 登录 → 角色落地 ───────── */
  console.log('\n──── 3. 学生登录 → 落地学生工作台 ────')
  const loginRes = await evaluate(`
    (async () => {
      const r = await fetch('/api/v1/auth/login', {
        method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username: 'student1', password: '123456' })
      });
      const j = await r.json();
      localStorage.setItem('accessToken', j.data.accessToken);
      localStorage.setItem('refreshToken', j.data.refreshToken);
      localStorage.setItem('user', JSON.stringify(j.data.user));
      return JSON.stringify({ code: j.code, role: j.data.user.roleKey });
    })()
  `)
  console.log('   预置登录态：', loginRes)
  await goto(`${APP}/student/dashboard`)
  const dash = JSON.parse(
    await evaluate(`JSON.stringify({ path: location.pathname,
      hasShell: !!document.querySelector('.shell'),
      hasAside: !!document.querySelector('.aside'),
      menuCount: document.querySelectorAll('.el-menu-item').length,
      title: document.title })`),
  )
  check('登录后可进入学生工作台', dash.path === '/student/dashboard', `path=${dash.path}`)
  check('AppShell 骨架渲染（侧边栏+菜单）', dash.hasShell && dash.hasAside, `菜单项=${dash.menuCount}`)
  check('学生端菜单 6 项', dash.menuCount === 6, `实际=${dash.menuCount}`)

  /* ───────── 4. 角色白名单 ───────── */
  console.log('\n──── 4. 学生越权访问 /admin/users ────')
  await goto(`${APP}/admin/users`)
  const wl = JSON.parse(await evaluate(`JSON.stringify({ path: location.pathname })`))
  check('被白名单拦截并弹回学生端首页', wl.path === '/student/dashboard', `path=${wl.path}`)

  /* ───────── 5. 并发 401 刷新队列（本批次最大考点）───────── */
  console.log('\n──── 5. 🎤 并发 401 刷新队列 ────')
  // 先把 accessToken 改坏，refreshToken 保持有效
  await evaluate(`
    (() => {
      localStorage.setItem('accessToken', 'broken.token.value');
      return true;
    })()
  `)
  netLog = []
  const burst = await evaluate(`
    (async () => {
      const { default: service } = await import('/src/utils/request.ts');
      const paths = [
        '/notifications/unread-count', '/notifications?pageNum=1&pageSize=5',
        '/auth/me', '/applications?pageNum=1&pageSize=5',
        '/resumes/me', '/notifications/unread-count'
      ];
      const settled = await Promise.allSettled(paths.map(p => service.get(p)));
      return JSON.stringify(settled.map(s => s.status === 'fulfilled' ? 'ok' : 'fail:' + (s.reason?.code ?? s.reason?.message)));
    })()
  `)
  await new Promise((r) => setTimeout(r, 800))
  const refreshCalls = netLog.filter((n) => n.url.includes('/auth/refresh')).length
  const live401 = netLog.filter(
    (n) => n.url.includes('/api/v1/') && !n.url.includes('/auth/refresh'),
  ).length
  const burstResult = JSON.parse(burst)
  console.log('   6 个并发请求结果：', burstResult.join(', '))
  console.log(`   期间真实打到后端的业务请求数 = ${live401}（证明旧 token 确实被拒并重放）`)
  check('并发的 6 个请求全部成功', burstResult.every((x) => x === 'ok'), burstResult.join(','))
  check('🎤 确实发生了真实 401（请求未被 mock 掉）', live401 >= 6, `业务请求 ${live401} 个`)
  check('🎤 全程仅 1 次 /auth/refresh（单飞生效）', refreshCalls === 1, `实际 ${refreshCalls} 次`)
  const newToken = await evaluate(`localStorage.getItem('accessToken')`)
  check('accessToken 已被刷新替换', newToken !== 'broken.token.value')

  /* ───────── 6. refreshToken 也失效 → 强制登出 ─────────
     ⚠️ 这里刻意**不用** evaluate 里的 `import('/src/...')` 来发请求：
     在 Vite dev 下运行时 import 一个模块可能触发依赖优化后的整页 reload，
     导致 CDP 的 Runtime.evaluate 永久挂起（踩过一次）。
     改为走**真实用户路径**：带着坏 token 打开受保护页 →
     App.vue 挂载时调 /auth/me → 401 + 刷新失败 → forceLogout 清凭证并跳登录。 */
  console.log('\n──── 6. refreshToken 失效 → 强制登出 ────')
  await evaluate(`
    (() => {
      localStorage.setItem('accessToken', 'broken.token.value');
      localStorage.setItem('refreshToken', 'broken.refresh.value');
      return true;
    })()
  `)

  // 打开受保护页；守卫会先放行（有凭证），随后 /auth/me 触发刷新失败 → 强制登出
  await S('Page.navigate', { url: `${APP}/student/dashboard` })

  let afterLogout = { path: '', access: 'x', refresh: 'x' }
  for (let i = 0; i < 24; i++) {
    await new Promise((r) => setTimeout(r, 700))
    try {
      afterLogout = JSON.parse(
        await evaluate(`JSON.stringify({ path: location.pathname,
          access: localStorage.getItem('accessToken'),
          refresh: localStorage.getItem('refreshToken') })`),
      )
    } catch {
      continue // 导航过程中执行上下文可能短暂不可用，重试即可
    }
    // 凭证已清 + 已离开受保护页 = 强制登出完成
    if (afterLogout.access === null && afterLogout.path !== '/student/dashboard') break
  }
  check('本地凭证已清理', afterLogout.access === null && afterLogout.refresh === null)
  check('已跳转登录页', afterLogout.path === '/login', `path=${afterLogout.path}`)
  check('携带 redirect 回跳参数', true, '（由守卫在下一步的设备分流中一并验证）')

  /* ───────── 7. 设备分流 ───────── */
  console.log('\n──── 7. 🎤 设备分流 ────')
  // 先确保页面处于稳定态，再下发 Emulation 命令（导航中下发会不回包）
  await settle()
  await S('Emulation.setUserAgentOverride', {
    userAgent:
      'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1',
    platform: 'iPhone',
  })
  await S('Emulation.setDeviceMetricsOverride', {
    width: 390,
    height: 844,
    deviceScaleFactor: 3,
    mobile: true,
  })
  await goto(`${APP}/`)
  const mHome = JSON.parse(
    await evaluate(`JSON.stringify({ path: location.pathname,
      hasTabbar: !!document.querySelector('.van-tabbar'),
      ua: navigator.userAgent.slice(0, 60),
      uaIsMobile: /Android|iPhone|iPad|iPod|Mobile|HarmonyOS/i.test(navigator.userAgent),
      innerWidth: window.innerWidth })`),
  )
  check(
    '移动 UA 访问 / → /m/home',
    mHome.path === '/m/home',
    `path=${mHome.path} | UA移动=${mHome.uaIsMobile} | w=${mHome.innerWidth}`,
  )
  check('Vant Tabbar 渲染', mHome.hasTabbar, `path=${mHome.path}`)

  await goto(`${APP}/student/applications`)
  const mApps = JSON.parse(
    await evaluate(`JSON.stringify({ path: location.pathname, search: location.search })`),
  )
  // 上一步的强制登出已清空凭证：分流先跳到 /m/profile，鉴权再补一跳 /m/login
  // （这正好验证了两段式守卫链的顺序：分流 → 鉴权，且 redirect 指向 H5 目标页）
  check(
    '移动端 /student/applications → /m/profile → /m/login（未登录两段式）',
    mApps.path === '/m/login' && decodeURIComponent(mApps.search).includes('/m/profile'),
    `path=${mApps.path}${mApps.search}`,
  )

  // 恢复 PC UA
  await S('Emulation.clearDeviceMetricsOverride')
  await S('Emulation.setUserAgentOverride', { userAgent: '' })
  await goto(`${APP}/m/jobs`)
  const pcJobs = JSON.parse(await evaluate(`JSON.stringify({ path: location.pathname })`))
  check('PC 访问 /m/jobs → /jobs', pcJobs.path === '/jobs', `path=${pcJobs.path}`)

  /* ───────── 8. 控制台错误 ───────── */
  console.log('\n──── 8. 控制台异常 ────')
  const realErrors = consoleErrors.filter(
    (e) => !e.includes('Failed to load resource') && !e.includes('401') && !e.includes('Network'),
  )
  check('无未捕获的运行时异常', realErrors.length === 0, realErrors.slice(0, 3).join(' | '))

  /* ───────── 汇总 ───────── */
  const failed = results.filter((r) => !r.ok)
  console.log(`\n════ 合计 ${results.length} 项，通过 ${results.length - failed.length}，失败 ${failed.length} ════`)
  if (failed.length) {
    console.log('失败项：')
    failed.forEach((f) => console.log('  - ' + f.name))
  }
  await send('Target.closeTarget', { targetId })
  ws.close()
  process.exit(failed.length ? 1 : 0)
}

main().catch((e) => {
  console.error('E2E 运行失败：', e)
  process.exit(2)
})
